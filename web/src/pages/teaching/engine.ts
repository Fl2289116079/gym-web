/** 教学演示（FR-20，v2.5.0）：3D 场景引擎——自 TeachingDemo.tsx 抽出的一次性建立部分。
 *  职责：renderer/场景/相机/OrbitControls 生命周期、render-on-demand 循环、
 *  关节拖拽（屏幕位移→世界系旋转增量）、身体拖拽移动站位、关键帧轨道播放时钟、
 *  攻击端轨迹采样与接触判定、标注/角度牌/目标点挂载。
 *  React 面板状态经 engine 方法同步进来；引擎只通过 hooks 回调向外汇报 */
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import {
  FigureRig, facingDegFromLandmarks, loadFigureTemplate,
  type JointInfo, type PhotoFitOptions, type PhotoFitResult, type Pose, type PoseLandmark,
} from './rig'
import { applyTrackAt, type FigTrack } from './timeline'
import { AttackTrail, CONTACT_RADIUS, TargetMarkers, TARGET_DEFS } from './targets'
import { AngleLabels, AnnotationLayer } from './annotations'

/** 默认机位放在模型正面一侧（人模面朝 +Z，rest 脚尖/膝盖朝 +Z 实测，见 rig.ts），第一眼看到的是正面 */
const CAMERA_HOME = { pos: new THREE.Vector3(2.4, 1.9, 3.6), target: new THREE.Vector3(0, 0.95, 0) }
/** 关节点拾取半径（像素）：拖/点都靠它，比射线拾取对隐藏叠加层更稳 */
const PICK_RADIUS = 28
/** 身体拾取兜底：点击地面处与某人模脚底的水平距离小于该值即选中拖动 */
const BODY_GRAB_R = 0.5
/** 站位可拖动范围（米），约等于地面圆盘内 */
const POS_LIMIT = { x: 3.2, zMin: -2.6, zMax: 3.6 }
const DIM_COLOR = '#8C96A8'
/** 人物配色的两种身体色（交替使用，便于区分相邻人模） */
const BODY_COLORS = [0xc9c9cf, 0xbfb8ae]

function webglAvailable(): boolean {
  try {
    const c = document.createElement('canvas')
    return !!(c.getContext('webgl2') ?? c.getContext('webgl'))
  } catch {
    return false
  }
}
export { webglAvailable }

export interface FigState {
  posX: number
  posZ: number
  facingDeg: number
  delayMs: number
}

export interface EngineHooks {
  onFigSelected: (index: number) => void
  onJointSelected: (name: string | null) => void
  /** 关节拖拽开始（用于 undo 入栈——此刻的姿势即改动前姿势） */
  onPoseGestureStart: (figIndex: number) => void
  /** 身体拖动中（站位实时同步给面板数值） */
  onFigMoved: (figIndex: number, posX: number, posZ: number) => void
  /** 拖拽结束（关节或身体），面板可刷新 */
  onGestureEnd: () => void
  /** 播放头推进（约 10Hz + 结束时），UI 更新进度条 */
  onPlayTick: (tMs: number) => void
  /** 播放自然结束（非循环） */
  onPlayEnd: () => void
  /** HUD：双方距离（米，null 不显示）与最近接触提示 */
  onHud: (hud: { distance: string | null; contact: string | null }) => void
}

export interface VisualOptions {
  selectedFig: number
  accentHex: string
  showLines: boolean
  showJoints: boolean
  jointScale: number
  stickMode: boolean
  torsoBox: boolean
  angleLabels: boolean
}

/** 摆姿势视角（v2.7.0 增 top = 2D 俯视） */
export type EditView = 'free' | 'front' | 'left' | 'right' | 'top'

/** 拾取命中：关节球（handle = −1）或胸部把手（handle ≥ 0，此时 jointIndex 同值） */
interface JointHit {
  figIndex: number
  jointIndex: number
  handle: number
  dist: number
}

export class TeachingEngine {
  readonly renderer: THREE.WebGLRenderer
  readonly scene: THREE.Scene
  readonly camera: THREE.PerspectiveCamera
  readonly controls: OrbitControls
  readonly annotations: AnnotationLayer

  template: THREE.Object3D | null = null
  figs: FigureRig[] = []
  private markers = new Map<FigureRig, TargetMarkers>()
  private angleLabels = new Map<FigureRig, AngleLabels>()

  // 面板同步值
  private states: FigState[] = []
  private tracks: (FigTrack | undefined)[] = []
  private visual: VisualOptions = { selectedFig: 0, accentHex: '#38BDF8', showLines: true, showJoints: true, jointScale: 1, stickMode: false, torsoBox: true, angleLabels: false }

  // 攻击设置
  private attackLimb = 'leg_joint_R_3'
  private attackFigIndex = 0
  private targetFigIndex: number | null = null
  private enabledTargets = new Set<string>()
  private trail: AttackTrail

  // 播放时钟
  playing = false
  playT = 0
  durationMs = 0
  speed = 1
  loop = false
  private forceRender = false
  private lastTickPushed = -1
  /** 本轮播放内已记录首次接触的目标 */
  private contacted = new Set<string>()
  private hudContact: string | null = null

  // 摆姿势视角：free = 3D 自由（OrbitControls），front/left/right/top = 2D 锁定正视图
  editView: EditView = 'free'
  /** 视角锁止（v2.6.1）：自由档下冻结当前机位，拖动只改画面两轴、不会误转视角 */
  viewLocked = false

  // 交互状态
  private drag: {
    fig: FigureRig
    figIndex: number
    /** 被抓的关节球（抓把手时为把手所属的胸关节） */
    picked: JointInfo
    /** 实际旋转的关节：抓球跟手=最近受控祖先；肩/髋/腰根部=自身；把手=胸骨 */
    rotateName: string
    rotateSelf: boolean
    /** ≥0 = 抓的是躯干盒上圈第几个胸部把手；−1 = 关节球 */
    handle: number
    lastX: number
    lastY: number
  } | null = null
  private move: { figIndex: number; grabX: number; grabZ: number } | null = null
  /** 悬停放大的目标：handle ≥ 0 为把手序号（此时 jointIndex 同值），−1 为关节球 */
  private hover: { figIndex: number; jointIndex: number; handle: number } | null = null
  private placing = false
  private groundPlane = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0)
  private raycaster = new THREE.Raycaster()
  private dirty = true
  private raf = 0
  private ro: ResizeObserver
  private lastFrameTime = 0
  private disposed = false
  private ground: THREE.Mesh
  private onControlsChange: () => void

  static create(host: HTMLDivElement, hooks: EngineHooks, jointScaleRef: { current: number }): TeachingEngine {
    return new TeachingEngine(host, hooks, jointScaleRef)
  }

  private constructor(
    readonly host: HTMLDivElement,
    private readonly hooks: EngineHooks,
    private readonly jointScaleRef: { current: number },
  ) {
    const renderer = new THREE.WebGLRenderer({ antialias: true, preserveDrawingBuffer: false })
    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
    renderer.shadowMap.enabled = true
    renderer.shadowMap.type = THREE.PCFSoftShadowMap
    renderer.domElement.className = 'teaching-canvas'
    host.appendChild(renderer.domElement)
    this.renderer = renderer

    const scene = new THREE.Scene()
    scene.background = new THREE.Color('#2e323b')
    scene.fog = new THREE.Fog('#2e323b', 8, 16)
    const ground = new THREE.Mesh(
      new THREE.CircleGeometry(6, 48),
      new THREE.MeshStandardMaterial({ color: '#343945', roughness: 0.95, metalness: 0 }),
    )
    ground.rotation.x = -Math.PI / 2
    ground.position.y = -0.002
    ground.receiveShadow = true
    scene.add(ground)
    const grid = new THREE.GridHelper(10, 20, 0x4a5060, 0x3a404c)
    ;(grid.material as THREE.Material).depthWrite = false
    scene.add(grid)
    this.ground = ground

    scene.add(new THREE.HemisphereLight(0xbfd4ff, 0x3a3f4a, 1.1))
    const dir = new THREE.DirectionalLight(0xffffff, 2.4)
    dir.position.set(3, 6, 4)
    dir.castShadow = true
    dir.shadow.mapSize.set(1024, 1024)
    dir.shadow.camera.left = -4
    dir.shadow.camera.right = 4
    dir.shadow.camera.top = 4
    dir.shadow.camera.bottom = -4
    scene.add(dir)

    const camera = new THREE.PerspectiveCamera(45, 1, 0.1, 50)
    camera.position.copy(CAMERA_HOME.pos)
    this.camera = camera
    const controls = new OrbitControls(camera, renderer.domElement)
    controls.target.copy(CAMERA_HOME.target)
    controls.enableDamping = true
    controls.dampingFactor = 0.08
    controls.maxPolarAngle = Math.PI * 0.52
    controls.minDistance = 1.5
    controls.maxDistance = 10
    this.controls = controls

    this.scene = scene
    this.annotations = new AnnotationLayer(scene)
    this.trail = new AttackTrail(scene)

    const resize = () => {
      const w = host.clientWidth
      const h = host.clientHeight
      if (w === 0 || h === 0) return
      renderer.setSize(w, h, false)
      camera.aspect = w / h
      camera.updateProjectionMatrix()
      this.dirty = true
    }
    this.ro = new ResizeObserver(resize)
    this.ro.observe(host)
    resize()

    const onControlsChange = () => { this.dirty = true }
    controls.addEventListener('change', onControlsChange)
    this.onControlsChange = onControlsChange

    const el = renderer.domElement
    el.addEventListener('pointerdown', (ev: PointerEvent) => this.onPointerDown(ev), { capture: true })
    el.addEventListener('pointermove', (ev: PointerEvent) => this.onPointerMove(ev))
    el.addEventListener('pointerup', () => this.endGesture())
    el.addEventListener('pointercancel', () => this.endGesture())

    this.lastFrameTime = performance.now()
    const loop = (now: number) => {
      this.raf = requestAnimationFrame(loop)
      const dt = Math.min(now - this.lastFrameTime, 100)
      this.lastFrameTime = now
      controls.update()
      if (this.playing) this.advancePlay(now, dt)
      if (this.dirty || this.forceRender) {
        this.figs.forEach((f) => f.updateOverlay())
        this.angleLabels.forEach((a, fig) => {
          if (fig === this.figs[this.visual.selectedFig]) a.update()
        })
        renderer.render(scene, camera)
        this.dirty = false
      }
    }
    this.raf = requestAnimationFrame(loop)
  }

  /** 加载模型模板；resolve 后即可 ensureFigCount */
  async init(): Promise<void> {
    const template = await loadFigureTemplate()
    if (this.disposed) return
    this.template = template
    this.dirty = true
  }

  dispose() {
    this.disposed = true
    cancelAnimationFrame(this.raf)
    this.ro.disconnect()
    this.controls.removeEventListener('change', this.onControlsChange)
    this.figs.forEach((f) => this.disposeFig(f))
    this.trail.dispose(this.scene)
    this.annotations.clear()
    this.ground.geometry.dispose()
    ;(this.ground.material as THREE.Material).dispose()
    this.controls.dispose()
    this.renderer.dispose()
    this.host.removeChild(this.renderer.domElement)
  }

  // ── 人物增减与面板同步 ─────────────────────────────────────────
  /** 补齐/裁剪到 n 具；新增的用默认配色。返回实际数量 */
  ensureFigCount(n: number): number {
    while (this.figs.length < n && this.template) {
      const fig = new FigureRig(this.template, BODY_COLORS[this.figs.length % BODY_COLORS.length], 0x38bdf8)
      this.scene.add(fig.root, fig.lines, fig.torsoBox, fig.torsoBoxEdges)
      fig.spheres.forEach((s) => this.scene.add(s))
      fig.stickBones.forEach((b) => this.scene.add(b))
      fig.handles.forEach((h) => this.scene.add(h))
      this.markers.set(fig, new TargetMarkers(fig))
      this.angleLabels.set(fig, new AngleLabels(fig, this.scene))
      this.figs.push(fig)
    }
    while (this.figs.length > n) {
      const fig = this.figs.pop()
      if (fig) this.disposeFig(fig)
    }
    this.dirty = true
    return this.figs.length
  }

  private disposeFig(fig: FigureRig) {
    this.markers.get(fig)?.dispose()
    this.markers.delete(fig)
    this.angleLabels.get(fig)?.dispose(this.scene)
    this.angleLabels.delete(fig)
    fig.dispose(this.scene)
  }

  setStates(states: FigState[]) {
    this.states = states
    states.forEach((s, i) => {
      this.figs[i]?.setPlacement(s.posX, s.posZ, s.facingDeg)
    })
    this.dirty = true
    this.updateHud()
  }

  setTracks(tracks: (FigTrack | undefined)[]) {
    this.tracks = tracks
    this.dirty = true
  }

  setVisual(v: VisualOptions) {
    this.visual = v
    const accent = new THREE.Color(v.accentHex)
    const dim = new THREE.Color(DIM_COLOR)
    this.figs.forEach((f, i) => {
      f.setSelection(i === v.selectedFig, accent, dim)
      f.setOverlayVisible(v.showLines, v.showJoints)
      f.setJointScale(v.jointScale)
      f.setStickMode(v.stickMode)
      f.setTorsoBox(v.torsoBox)
    })
    const selFig = this.figs[v.selectedFig]
    this.angleLabels.forEach((a, fig) => a.setVisible(v.angleLabels && fig === selFig))
    this.dirty = true
  }

  /** 视角预设：正面/侧面/背面/默认（自由视角交给 OrbitControls） */
  setView(kind: 'front' | 'side' | 'back' | 'home') {
    const t = CAMERA_HOME.target.clone()
    const d = 4.4
    // 从俯视档切过来时 up 还指着 −Z，不扶正画面会横着
    this.camera.up.set(0, 1, 0)
    if (kind === 'front') this.camera.position.set(0, 1.6, d)
    else if (kind === 'side') this.camera.position.set(d, 1.6, 0)
    else if (kind === 'back') this.camera.position.set(0, 1.6, -d)
    else this.camera.position.copy(CAMERA_HOME.pos)
    this.controls.target.copy(t)
    this.dirty = true
  }

  /** 摆姿势视角（v2.6.0）：2D 档相机锁定在正视图（拉远+收窄视场角，正交感强、
   *  拖动严格映射画面两轴）、禁 OrbitControls；3D 自由档恢复。切档解除手动锁止。
   *  俯视档（v2.7.0）：相机在头顶正上方、up 指向 −Z——画面下方 = 人物前方、画面右方 = 人物左侧，
   *  与正视图同一套左右口径；OrbitControls.update 每帧按 camera.up 重算朝向，正上方由它做极点保护 */
  setEditView(mode: EditView) {
    this.editView = mode
    this.viewLocked = false
    if (mode !== 'top') this.camera.up.set(0, 1, 0)
    if (mode === 'free') {
      this.controls.enabled = true
      this.camera.fov = 45
    } else {
      this.controls.enabled = false
      this.camera.fov = 30
      const d = 4.2
      if (mode === 'front') this.camera.position.set(0, 0.95, d)
      else if (mode === 'left') this.camera.position.set(d, 0.95, 0) // 人左 = +X
      else if (mode === 'right') this.camera.position.set(-d, 0.95, 0)
      else {
        // 俯视距离与其它 2D 档一致（画面上下约 ±1.1m），踢腿伸出时不超出画面
        this.camera.up.set(0, 0, -1)
        this.camera.position.set(0, 0.95 + 4.2, 0)
      }
      this.controls.target.set(0, 0.95, 0)
    }
    this.figs.forEach((f) => f.setHeadShrunk(mode === 'top'))
    this.camera.updateProjectionMatrix()
    this.dirty = true
  }

  /** 视角锁止（v2.6.1）：自由档下把当前机位冻住（任意角度都行），关节拖拽
   *  本来就按「视线平面」映射，锁住后拖动只改画面两轴、不会再误转视角。
   *  空格键切换（UI 同步有按钮） */
  setViewLocked(on: boolean) {
    this.viewLocked = on
    this.restoreControls()
    this.dirty = true
  }

  resetCamera() {
    this.camera.position.copy(CAMERA_HOME.pos)
    this.controls.target.copy(CAMERA_HOME.target)
    this.camera.fov = 45
    this.camera.up.set(0, 1, 0)
    this.camera.updateProjectionMatrix()
    this.controls.enabled = true
    this.editView = 'free'
    this.viewLocked = false
    this.figs.forEach((f) => f.setHeadShrunk(false))
    this.dirty = true
  }

  // ── 攻击配置 ────────────────────────────────────────────────
  setAttackConfig(cfg: { attackFigIndex: number; limb: string; targetFigIndex: number | null; targets: string[]; showTrail: boolean }) {
    this.attackFigIndex = cfg.attackFigIndex
    this.attackLimb = cfg.limb
    this.targetFigIndex = cfg.targetFigIndex
    this.enabledTargets = new Set(cfg.targets)
    this.trail.line.visible = cfg.showTrail
    if (!cfg.showTrail) this.trail.clear()
    // 目标点标记只挂在目标人物身上，其余全部隐藏
    this.markers.forEach((m, fig) => {
      const idx = this.figs.indexOf(fig)
      m.setVisible(idx === cfg.targetFigIndex ? this.enabledTargets : new Set())
    })
    this.resetContacts()
    this.dirty = true
  }

  clearTrail() {
    this.trail.clear()
    this.dirty = true
  }

  /** 摆姿势后统一走这里：轨迹采样 + 接触判定 + HUD */
  private afterPoseChanged() {
    const attackFig = this.figs[this.attackFigIndex]
    if (attackFig && this.trail.line.visible) {
      const j = attackFig.jointByName(this.attackLimb)
      if (j) {
        const p = j.bone.getWorldPosition(new THREE.Vector3())
        this.trail.push(p)
      }
    }
    this.checkContacts()
    this.updateHud()
  }

  private checkContacts() {
    if (this.targetFigIndex == null) return
    const markers = this.markers.get(this.figs[this.targetFigIndex])
    const attackFig = this.figs[this.attackFigIndex]
    if (!markers || !attackFig) return
    const limb = attackFig.jointByName(this.attackLimb)
    if (!limb) return
    const lp = limb.bone.getWorldPosition(new THREE.Vector3())
    const tp = new THREE.Vector3()
    for (const def of TARGET_DEFS) {
      // worldPos 对未启用的点返回 null，天然只判定勾选中的目标
      const p = markers.worldPos(def.key, tp)
      const hit = !!p && p.distanceTo(lp) < CONTACT_RADIUS
      markers.setHit(def.key, hit)
      if (hit && this.playing && !this.contacted.has(def.key)) {
        this.contacted.add(def.key)
        this.hudContact = `触及${def.label} @ ${(this.playT / 1000).toFixed(1)}s`
        this.updateHud()
      }
    }
  }

  private resetContacts() {
    this.contacted.clear()
    this.hudContact = null
    this.markers.forEach((m) => m.resetHits())
    this.updateHud()
  }

  private lastHudDistance: string | null = null
  private lastHudContact: string | null = null

  private updateHud() {
    let distance: string | null = null
    const a = this.figs[this.attackFigIndex]
    const b = this.targetFigIndex != null ? this.figs[this.targetFigIndex] : undefined
    if (a && b && a !== b) {
      const dx = a.root.position.x - b.root.position.x
      const dz = a.root.position.z - b.root.position.z
      distance = `${Math.hypot(dx, dz).toFixed(2)} m`
    }
    // 播放期间每帧都会走到这里，值没变就不回调 React，避免面板跟着渲染
    if (distance !== this.lastHudDistance || this.hudContact !== this.lastHudContact) {
      this.lastHudDistance = distance
      this.lastHudContact = this.hudContact
      this.hooks.onHud({ distance, contact: this.hudContact })
    }
  }

  // ── 播放 ────────────────────────────────────────────────────
  setForceRender(on: boolean) {
    this.forceRender = on
    if (on) this.dirty = true
  }

  playFromStart(durationMs: number) {
    this.durationMs = durationMs
    this.playT = 0
    this.playing = true
    this.lastTickPushed = -1
    this.resetContacts()
    this.dirty = true
    this.hooks.onPlayTick(0)
  }

  pause() {
    this.playing = false
    this.dirty = true
  }

  resume() {
    if (this.playT >= this.durationMs) this.playT = 0
    this.playing = true
    this.lastFrameTime = performance.now()
    this.dirty = true
  }

  seek(tMs: number) {
    this.playing = false
    this.playT = tMs
    this.applyTracks()
    this.hooks.onPlayTick(tMs)
    this.dirty = true
  }

  setSpeed(s: number) {
    this.speed = s
  }

  setLoop(on: boolean) {
    this.loop = on
  }

  /** reduced-motion：不做动画，直接摆到末帧 */
  jumpToEnd() {
    this.seek(this.durationMs)
  }

  private advancePlay(_now: number, dtMs: number) {
    this.playT += dtMs * this.speed
    if (this.playT >= this.durationMs) {
      if (this.loop) {
        this.playT = 0
        this.resetContacts()
      } else {
        this.playT = this.durationMs
        this.playing = false
        this.applyTracks()
        this.afterPoseChanged()
        this.pushTick(true)
        this.hooks.onPlayEnd()
        this.dirty = true
        return
      }
    }
    this.applyTracks()
    this.afterPoseChanged()
    this.pushTick(false)
    this.dirty = true
  }

  private pushTick(force: boolean) {
    const bucket = Math.floor(this.playT / 100)
    if (force || bucket !== this.lastTickPushed) {
      this.lastTickPushed = bucket
      this.hooks.onPlayTick(this.playT)
    }
  }

  /** 把所有人物摆到当前播放时刻（含起始延迟） */
  private applyTracks() {
    this.figs.forEach((fig, i) => {
      applyTrackAt(fig, this.tracks[i], this.playT - (this.states[i]?.delayMs ?? 0))
    })
    // 逐关节插值会改 bone.quaternion，叠加层由此统一在渲染前 updateOverlay
  }

  // ── 指针交互 ────────────────────────────────────────────────
  private ndc(x: number, y: number): THREE.Vector2 {
    const rect = this.renderer.domElement.getBoundingClientRect()
    return new THREE.Vector2(((x - rect.left) / rect.width) * 2 - 1, -((y - rect.top) / rect.height) * 2 + 1)
  }

  /** 关节球与胸部把手共用一套屏幕就近拾取；handle = −1 表示关节球，≥ 0 为把手序号 */
  private pickJoint(clientX: number, clientY: number): JointHit | null {
    const rect = this.renderer.domElement.getBoundingClientRect()
    const px = clientX - rect.left
    const py = clientY - rect.top
    const v = new THREE.Vector3()
    let best: JointHit | null = null
    const consider = (figIndex: number, jointIndex: number, handle: number) => {
      v.project(this.camera)
      if (v.z > 1) return
      const sx = (v.x * 0.5 + 0.5) * rect.width
      const sy = (-v.y * 0.5 + 0.5) * rect.height
      const dist = Math.hypot(sx - px, sy - py)
      if (dist > PICK_RADIUS) return
      if (!best || dist < best.dist) best = { figIndex, jointIndex, handle, dist }
    }
    for (let figIndex = 0; figIndex < this.figs.length; figIndex++) {
      const fig = this.figs[figIndex]
      for (let jointIndex = 0; jointIndex < fig.joints.length; jointIndex++) {
        fig.joints[jointIndex].bone.getWorldPosition(v)
        consider(figIndex, jointIndex, -1)
      }
      for (let k = 0; k < fig.handles.length; k++) {
        if (!fig.handles[k].visible) continue
        fig.handleWorld(k, v)
        consider(figIndex, k, k)
      }
    }
    return best
  }

  /** 悬停放大的目标网格：把手用 0.75 倍基准（与 setJointScale 一致） */
  private setHoverScale(h: { figIndex: number; jointIndex: number; handle: number }, big: boolean) {
    const f = this.figs[h.figIndex]
    const mesh = h.handle >= 0 ? f?.handles[h.handle] : f?.spheres[h.jointIndex]
    if (!mesh) return
    const base = this.jointScaleRef.current * (h.handle >= 0 ? 0.75 : 1)
    mesh.scale.setScalar(big ? base * 1.7 : base)
  }

  /** 身体拾取：先射线测人模本体（含火柴杆），落空退化为「点地面就近」 */
  private pickBody(clientX: number, clientY: number): number | null {
    this.raycaster.setFromCamera(this.ndc(clientX, clientY), this.camera)
    const roots = this.figs.map((f) => f.root)
    const hits = this.raycaster.intersectObjects(roots, true)
    if (hits.length) {
      let obj: THREE.Object3D | null = hits[0].object
      while (obj) {
        const idx = this.figs.findIndex((f) => f.root === obj)
        if (idx >= 0) return idx
        obj = obj.parent
      }
    }
    const p = new THREE.Vector3()
    if (!this.raycaster.ray.intersectPlane(this.groundPlane, p)) return null
    let best: number | null = null
    let bestDist = BODY_GRAB_R
    this.figs.forEach((f, i) => {
      const d = Math.hypot(f.root.position.x - p.x, f.root.position.z - p.z)
      if (d < bestDist) {
        bestDist = d
        best = i
      }
    })
    return best
  }

  /** 标注放置模式：下一次点击场景任意位置回调世界坐标 */
  setPlacing(on: boolean) {
    this.placing = on
    if (on) this.controls.enabled = false
    else this.restoreControls()
  }

  private onPointerDown(ev: PointerEvent) {
    if (!this.figs.length) return
    if (this.placing) {
      this.raycaster.setFromCamera(this.ndc(ev.clientX, ev.clientY), this.camera)
      const hits = this.raycaster.intersectObjects(this.figs.map((f) => f.root), true)
      const p = new THREE.Vector3()
      if (hits.length) p.copy(hits[0].point)
      else {
        // 2D 锁定视角下地面几乎与视线平行、交点会飘远，改用过画面中心的视线平面（映射稳定）
        const plane =
          this.editView === 'free'
            ? this.groundPlane
            : new THREE.Plane().setFromNormalAndCoplanarPoint(this.camera.getWorldDirection(new THREE.Vector3()), new THREE.Vector3(0, 0.95, 0))
        if (!this.raycaster.ray.intersectPlane(plane, p)) return
      }
      ev.stopPropagation()
      this.placing = false
      this.restoreControls()
      this.onPlacePoint?.(p)
      return
    }
    const hit = this.pickJoint(ev.clientX, ev.clientY)
    if (hit) {
      ev.stopPropagation()
      // 播放中直接拖关节会被下一帧插值覆盖，先自动暂停并把播放头停住
      if (this.playing) {
        this.playing = false
        this.hooks.onPlayEnd()
      }
      this.controls.enabled = false
      const fig = this.figs[hit.figIndex]
      // 胸部把手（v2.7.0）：抓的是躯干盒上圈的把手，转的永远是胸骨（脊柱与腰不动）。
      // 把手不在骨骼轴线上，旋转量在 onPointerMove 里按「画面平面内的分量」算（见那里的注释）
      const isHandle = hit.handle >= 0
      const picked = isHandle ? fig.jointByName('torso_joint_3') : fig.joints[hit.jointIndex]
      if (!picked) {
        this.restoreControls()
        return
      }
      // 「抓球跟手」（v2.6.0）：抓哪个圆点，哪个圆点跟鼠标走（旋转其受控父关节）。
      // 例外：肩/髋/腰是肢体挂点，按住时改为调整该段肢体指向（自身旋转、下一段末端跟随）——
      // 否则抓肩会变成弯躯干，不符合直觉
      const anc = fig.nearestControlledAncestor(picked.name)
      const isLimbRoot = /^(arm|leg)_joint_[LR]_1$/.test(picked.name)
      const rotateSelf = isLimbRoot || picked.name === 'torso_joint_1' || !anc
      const rotateName = isHandle ? picked.name : rotateSelf ? picked.name : anc!.name
      if (this.hover) this.setHoverScale(this.hover, false)
      this.drag = {
        fig,
        figIndex: hit.figIndex,
        picked,
        rotateName,
        rotateSelf: isHandle ? false : rotateSelf,
        handle: hit.handle,
        lastX: ev.clientX,
        lastY: ev.clientY,
      }
      this.hover = null
      try {
        this.renderer.domElement.setPointerCapture(ev.pointerId)
      } catch {
        /* 合成事件没有活动指针，忽略 */
      }
      this.hooks.onFigSelected(hit.figIndex)
      this.hooks.onJointSelected(picked.name)
      this.hooks.onPoseGestureStart(hit.figIndex)
      this.dirty = true
      return
    }
    // 拖身体移站位只在 3D 自由档提供：2D 锁定视角下地面与视线近平行、交点不稳，
    // 站位调整走攻防页的步进按钮（深度/横向各自有明确的视图）
    if (this.editView === 'free') {
      const bodyIdx = this.pickBody(ev.clientX, ev.clientY)
      if (bodyIdx != null) {
        ev.stopPropagation()
        this.controls.enabled = false
        this.raycaster.setFromCamera(this.ndc(ev.clientX, ev.clientY), this.camera)
        const p = new THREE.Vector3()
        this.raycaster.ray.intersectPlane(this.groundPlane, p)
        const root = this.figs[bodyIdx].root.position
        this.move = { figIndex: bodyIdx, grabX: p.x - root.x, grabZ: p.z - root.z }
        try {
          this.renderer.domElement.setPointerCapture(ev.pointerId)
        } catch {
          /* 忽略 */
        }
        this.hooks.onFigSelected(bodyIdx)
        this.hooks.onJointSelected(null)
        this.dirty = true
      }
    }
  }

  private onPointerMove(ev: PointerEvent) {
    const drag = this.drag
    if (!drag && !this.move) {
      // 悬停提示：离关节近时放大该关节球（手尖点不参与放大）；把手同样放大
      const hit = this.pickJoint(ev.clientX, ev.clientY)
      const next = hit ? { figIndex: hit.figIndex, jointIndex: hit.jointIndex, handle: hit.handle } : null
      const same =
        next && this.hover && next.figIndex === this.hover.figIndex && next.jointIndex === this.hover.jointIndex && next.handle === this.hover.handle
      if (!same) {
        if (this.hover) this.setHoverScale(this.hover, false)
        if (next) this.setHoverScale(next, true)
        this.hover = next
        this.dirty = true
      }
      return
    }
    if (drag) {
      const dx = ev.clientX - drag.lastX
      const dy = ev.clientY - drag.lastY
      drag.lastX = ev.clientX
      drag.lastY = ev.clientY
      if (dx === 0 && dy === 0) return
      // 「抓球跟手 / 根部调指向」（v2.6.0）：骨骼 minimal 旋转指向
      // 「鼠标射线 ∩ 过旋转关节的视线平面」——替换旧的屏幕位移→绕相机轴映射
      // （肢体朝屏幕内外时手感错乱、抓球不跟手的根源）。2D 锁定视角下相机正对
      // 坐标轴，该平面退化为严格的画面两轴映射
      const rotateJoint = drag.fig.jointByName(drag.rotateName)
      if (!rotateJoint) return
      const pivot = rotateJoint.bone.getWorldPosition(new THREE.Vector3())
      const end =
        drag.handle >= 0
          ? drag.fig.handleWorld(drag.handle, new THREE.Vector3())
          : drag.rotateSelf
            ? drag.fig.trackedEndWorld(drag.rotateName, new THREE.Vector3())
            : drag.picked.bone.getWorldPosition(new THREE.Vector3())
      if (!end) return
      const u = end.sub(pivot)
      if (u.lengthSq() < 1e-8) return
      u.normalize()
      // 把手不在骨骼轴线上，躯干一拧它就带深度分量；照原样做 minimal 旋转会把这份深度也「掰直」，
      // 正视图里拖侧把手会顺带改扭转角。只取画面平面内的分量再转，旋转轴就与视线轴重合，
      // 把手在屏幕上的方向严格跟手、深度不动（俯视=纯扭转、正视=侧屈、侧视=前倾）。
      // 把手几乎正对/背对相机时投影太短不稳定，退回原方向
      if (drag.handle >= 0) {
        const viewDir = this.camera.getWorldDirection(new THREE.Vector3())
        const planar = u.clone().addScaledVector(viewDir, -u.dot(viewDir))
        if (planar.length() > 0.2) u.copy(planar).normalize()
      }
      this.raycaster.setFromCamera(this.ndc(ev.clientX, ev.clientY), this.camera)
      const plane = new THREE.Plane().setFromNormalAndCoplanarPoint(this.camera.getWorldDirection(new THREE.Vector3()), pivot)
      const target = this.raycaster.ray.intersectPlane(plane, new THREE.Vector3())
      if (!target) return
      const v = target.sub(pivot)
      if (v.lengthSq() < 1e-8) return
      v.normalize()
      // u、v 几乎同向时 minimal 旋转为零，setFromUnitVectors 自然给出单位四元数
      const qWorld = new THREE.Quaternion().setFromUnitVectors(u, v)
      drag.fig.rotateJointWorld(rotateJoint, qWorld)
      this.afterPoseChanged()
      this.dirty = true
      return
    }
    if (this.move) {
      this.raycaster.setFromCamera(this.ndc(ev.clientX, ev.clientY), this.camera)
      const p = new THREE.Vector3()
      if (!this.raycaster.ray.intersectPlane(this.groundPlane, p)) return
      const st = this.states[this.move.figIndex]
      const nx = THREE.MathUtils.clamp(p.x - this.move.grabX, -POS_LIMIT.x, POS_LIMIT.x)
      const nz = THREE.MathUtils.clamp(p.z - this.move.grabZ, POS_LIMIT.zMin, POS_LIMIT.zMax)
      if (st && (Math.abs(st.posX - nx) > 0.001 || Math.abs(st.posZ - nz) > 0.001)) {
        st.posX = nx
        st.posZ = nz
        this.figs[this.move.figIndex].setPlacement(nx, nz, st.facingDeg)
        this.hooks.onFigMoved(this.move.figIndex, nx, nz)
        this.afterPoseChanged()
        this.dirty = true
      }
    }
  }

  /** 按当前视角状态恢复 OrbitControls：锁止中或 2D 档都保持禁用 */
  private restoreControls() {
    this.controls.enabled = !this.viewLocked && this.editView === 'free'
  }

  private endGesture() {
    if (this.drag || this.move) {
      this.drag = null
      this.move = null
      // 不能无脑 re-enable：2D 档/手动锁止下拖完关节要继续锁着视角（v2.6.0 的回归 bug）
      this.restoreControls()
      this.hooks.onGestureEnd()
      this.dirty = true
    }
  }

  /** 标注放置回调（UI 在 setPlacing(true) 之后设置） */
  onPlacePoint: ((pos: THREE.Vector3) => void) | null = null

  // ── 撤销支持 ────────────────────────────────────────────────
  snapshotPoses(): Pose[] {
    return this.figs.map((f) => f.snapshot())
  }

  applyPoses(poses: Pose[]) {
    poses.forEach((p, i) => this.figs[i]?.applyPose(p))
    this.afterPoseChanged()
    this.dirty = true
  }

  resetAllPoses() {
    this.figs.forEach((f) => f.resetPose())
    this.afterPoseChanged()
    this.dirty = true
  }

  /** 单关节世界系欧拉增量（度）读写，供面板数值输入 */
  getJointDelta(figIndex: number, name: string): [number, number, number] | null {
    return this.figs[figIndex]?.getJointDelta(name) ?? null
  }

  setJointDelta(figIndex: number, name: string, d: [number, number, number]) {
    const fig = this.figs[figIndex]
    if (!fig) return
    fig.setJointDelta(name, d)
    this.afterPoseChanged()
    this.dirty = true
  }

  /** 引擎外完成的摆姿势操作（预设套用/复制姿势/数值修改后）调用：刷新轨迹、接触与画面 */
  notifyPoseEdited() {
    this.afterPoseChanged()
    this.dirty = true
  }

  /** 躯干扭转角（度，v2.7.0）：肩线相对髋线绕躯干轴的夹角，正数 = 肩向人物右侧转 */
  getTorsoTwist(figIndex: number): number {
    return this.figs[figIndex]?.getTorsoTwist() ?? 0
  }

  /** 把躯干扭转角调到目标值（只转胸骨），供面板滑杆 */
  setTorsoTwist(figIndex: number, deg: number) {
    const fig = this.figs[figIndex]
    if (!fig) return
    fig.setTorsoTwist(deg)
    this.afterPoseChanged()
    this.dirty = true
  }

  /** 照片生成姿势（v2.8.0，PRD 4.18 规则 12）：先按肩线 / 髋线把人物整体朝向摆到照片方向（root 朝向先定，
   *  之后各段骨骼按世界系绝对方向对齐，画面上的结果就是照片方向），再逐段拟合；没认准的关节标黄。
   *  返回 facingDeg 供面板把「朝向」数值同步过来 */
  applyPhotoPose(figIndex: number, world: PoseLandmark[], opts: PhotoFitOptions = {}): PhotoFitResult & { facingDeg: number | null } {
    const fig = this.figs[figIndex]
    if (!fig) return { skipped: [], meanVis: 0, facingDeg: null }
    const facingDeg = facingDegFromLandmarks(world)
    if (facingDeg != null) {
      const st = this.states[figIndex]
      fig.setPlacement(st?.posX ?? fig.root.position.x, st?.posZ ?? fig.root.position.z, facingDeg)
    }
    const res = fig.applyPhotoPose(world, opts)
    fig.setJointWarnings(res.skipped)
    this.afterPoseChanged()
    this.dirty = true
    return { ...res, facingDeg }
  }
}
