/** 教学演示（FR-20，PRD 4.18，v2.4.0）：3D 人模摆姿势教学工具。
 *  左侧控制面板 + 右侧 three.js 场景：拖动关节转骨骼（屏幕位移 → 世界系旋转增量，
 *  经父级四元数共轭转回骨骼局部系），空白处 OrbitControls 转视角。
 *  render-on-demand：静止时不渲染，只有拖拽/过渡播放/视角变化才画帧（PRD 4.18 省资源规则）。
 *  本页 React.lazy 懒加载，three.js 只进本页异步 chunk（App.tsx） */
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Alert, Button, Card, ColorPicker, Divider, Segmented, Slider, Space, Spin, Switch, Tooltip, Typography } from 'antd'
import { DownloadOutlined, FullscreenOutlined, FullscreenExitOutlined, PlayCircleOutlined, PauseCircleOutlined, RedoOutlined } from '@ant-design/icons'
import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { FigureRig, loadFigureTemplate, type Pose } from './rig'
import { FIGURE_LABELS, POSE_PRESETS } from './poses'
import './teaching.css'

/** 默认机位放在模型正面一侧（人模面朝 +Z，rest 脚尖/膝盖朝 +Z 实测，见 rig.ts），第一眼看到的是正面 */
const CAMERA_HOME = { pos: new THREE.Vector3(2.4, 1.9, 3.6), target: new THREE.Vector3(0, 0.95, 0) }
/** 过渡时长（PRD 4.18 规则 3：约 1.5 秒） */
const PLAY_MS = 1500
/** 关节点拾取半径（像素）：拖/点都靠它，比射线拾取对隐藏叠加层更稳 */
const PICK_RADIUS = 28
const DIM_COLOR = '#8C96A8'

function webglAvailable(): boolean {
  try {
    const c = document.createElement('canvas')
    return !!(c.getContext('webgl2') ?? c.getContext('webgl'))
  } catch {
    return false
  }
}

/** 场景引擎：一次创建，随页面卸载销毁；React 状态经 ref 桥接进来 */
interface Engine {
  renderer: THREE.WebGLRenderer
  scene: THREE.Scene
  camera: THREE.PerspectiveCamera
  controls: OrbitControls
  template: THREE.Object3D | null
  figs: FigureRig[]
  drag: { fig: FigureRig; jointIndex: number; lastX: number; lastY: number } | null
  play: { from: Pose; to: Pose; t0: number; dir: 1 | -1 } | null
  hover: { figIndex: number; jointIndex: number } | null
  dirty: boolean
}

/** 人物配色的两种身体色（交替使用，便于区分相邻人模） */
const BODY_COLORS = [0xc9c9cf, 0xbfb8ae]

export default function TeachingDemo() {
  const hostRef = useRef<HTMLDivElement>(null)
  const engineRef = useRef<Engine | null>(null)
  const [webglOk] = useState(webglAvailable)
  const [ready, setReady] = useState(false)
  const [loadError, setLoadError] = useState<string | null>(null)
  const [figCount, setFigCount] = useState(1)
  const [selectedFig, setSelectedFig] = useState(0)
  const [showLines, setShowLines] = useState(true)
  const [showJoints, setShowJoints] = useState(true)
  const [stickMode, setStickMode] = useState(false)
  const [accentHex, setAccentHex] = useState('#38BDF8')
  const [jointScale, setJointScale] = useState(1)
  const [playing, setPlaying] = useState(false)
  const [fullscreen, setFullscreen] = useState(false)

  // PRD 4.18 规则 5：系统开启「减弱动态效果」时过渡直接切换姿势
  const prefersReduced = useMemo(
    () => typeof window !== 'undefined' && !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches,
    [],
  )

  const markDirty = useCallback(() => {
    const e = engineRef.current
    if (e) e.dirty = true
  }, [])

  // 状态 ref：一次性建立的指针监听器（悬停恢复关节球尺寸）要读最新面板值
  const jointScaleRef = useRef(jointScale)
  jointScaleRef.current = jointScale

  /** 布局：n 具人模沿 x 轴一排，间距 1.0m 居中 */
  const layoutFigs = useCallback(() => {
    const e = engineRef.current
    if (!e) return
    const n = e.figs.length
    e.figs.forEach((f, i) => {
      f.root.position.set((i - (n - 1) / 2) * 1.0, 0, 0)
    })
    markDirty()
  }, [markDirty])

  /** 按屏幕坐标拾取最近关节（显示设置关闭时照样可拖）。
   *  用 for 循环而非 forEach：闭包里的赋值不参与 TS 控制流收窄，`best` 会被误收窄成 null */
  const pickJoint = useCallback((clientX: number, clientY: number) => {
    const e = engineRef.current
    const host = hostRef.current
    if (!e || !host) return null
    const rect = host.getBoundingClientRect()
    const px = clientX - rect.left
    const py = clientY - rect.top
    const v = new THREE.Vector3()
    let best: { figIndex: number; jointIndex: number; dist: number } | null = null
    for (let figIndex = 0; figIndex < e.figs.length; figIndex++) {
      const fig = e.figs[figIndex]
      for (let jointIndex = 0; jointIndex < fig.joints.length; jointIndex++) {
        const j = fig.joints[jointIndex]
        j.bone.getWorldPosition(v)
        v.project(e.camera)
        if (v.z > 1) continue
        const sx = (v.x * 0.5 + 0.5) * rect.width
        const sy = (-v.y * 0.5 + 0.5) * rect.height
        const dist = Math.hypot(sx - px, sy - py)
        if (dist > PICK_RADIUS) continue
        if (!best || dist < best.dist) best = { figIndex, jointIndex, dist }
      }
    }
    return best
  }, [])

  // ── 场景生命周期 ───────────────────────────────────────────────
  useEffect(() => {
    if (!webglOk || !hostRef.current) return
    const host = hostRef.current
    const renderer = new THREE.WebGLRenderer({ antialias: true })
    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
    renderer.shadowMap.enabled = true
    renderer.shadowMap.type = THREE.PCFSoftShadowMap
    renderer.domElement.className = 'teaching-canvas'
    host.appendChild(renderer.domElement)

    const scene = new THREE.Scene()
    scene.background = new THREE.Color('#2e323b')
    scene.fog = new THREE.Fog('#2e323b', 8, 16)
    // 地面：暗色圆盘 + 网格（参考「姿态插值」类工具的场景样式）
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
    const controls = new OrbitControls(camera, renderer.domElement)
    controls.target.copy(CAMERA_HOME.target)
    controls.enableDamping = true
    controls.dampingFactor = 0.08
    controls.maxPolarAngle = Math.PI * 0.52
    controls.minDistance = 1.5
    controls.maxDistance = 10

    const engine: Engine = { renderer, scene, camera, controls, template: null, figs: [], drag: null, play: null, hover: null, dirty: true }
    engineRef.current = engine

    const resize = () => {
      const w = host.clientWidth
      const h = host.clientHeight
      if (w === 0 || h === 0) return
      renderer.setSize(w, h, false)
      camera.aspect = w / h
      camera.updateProjectionMatrix()
      engine.dirty = true
    }
    const ro = new ResizeObserver(resize)
    ro.observe(host)
    resize()

    // render-on-demand：controls/拖拽/播放把 dirty 置位，静止时不画帧
    const onControlsChange = () => { engine.dirty = true }
    controls.addEventListener('change', onControlsChange)
    let raf = 0
    const loop = (now: number) => {
      raf = requestAnimationFrame(loop)
      controls.update()
      if (engine.play) {
        const p = engine.play
        let u = (now - p.t0) / PLAY_MS
        if (u >= 1) {
          if (p.dir === 1) {
            // 往返循环（教学反复看动作轨迹），直到点「停止」
            p.dir = -1
            p.t0 = now
            u = 0
          } else {
            p.dir = 1
            p.t0 = now
            u = 0
          }
        }
        const eased = u * u * (3 - 2 * u)
        const t = p.dir === 1 ? eased : 1 - eased
        if (engine.figs[0]) engine.figs[0].lerpPose(p.from, p.to, t)
        engine.dirty = true
      }
      if (engine.dirty) {
        engine.figs.forEach((f) => f.updateOverlay())
        renderer.render(scene, camera)
        engine.dirty = false
      }
    }
    raf = requestAnimationFrame(loop)

    // ── 关节拖拽：capture 阶段先于 OrbitControls 处理，命中关节就临时禁掉视角控制 ──
    const setJointScaleFor = (figIndex: number, jointIndex: number, scale: number) => {
      const fig = engine.figs[figIndex]
      if (fig?.spheres[jointIndex]) fig.spheres[jointIndex].scale.setScalar(scale)
    }
    const onPointerDown = (ev: PointerEvent) => {
      if (!engine.figs.length) return
      const hit = pickJoint(ev.clientX, ev.clientY)
      if (!hit) return
      ev.stopPropagation()
      controls.enabled = false
      engine.drag = { fig: engine.figs[hit.figIndex], jointIndex: hit.jointIndex, lastX: ev.clientX, lastY: ev.clientY }
      engine.hover = null
      // 合成事件/已释放指针没有活动 pointer，捕获失败不影响拖拽本身
      try {
        host.setPointerCapture(ev.pointerId)
      } catch {
        /* 忽略 */
      }
      setSelectedFig(hit.figIndex)
      markDirty()
    }
    const onPointerMove = (ev: PointerEvent) => {
      const drag = engine.drag
      if (!drag) {
        // 悬停提示：离关节近时放大该关节球
        const hit = pickJoint(ev.clientX, ev.clientY)
        const next = hit && { figIndex: hit.figIndex, jointIndex: hit.jointIndex }
        const same = next && engine.hover && next.figIndex === engine.hover.figIndex && next.jointIndex === engine.hover.jointIndex
        if (!same) {
          if (engine.hover) setJointScaleFor(engine.hover.figIndex, engine.hover.jointIndex, jointScaleRef.current)
          if (next) setJointScaleFor(next.figIndex, next.jointIndex, jointScaleRef.current * 1.7)
          engine.hover = next
          markDirty()
        }
        return
      }
      const dx = ev.clientX - drag.lastX
      const dy = ev.clientY - drag.lastY
      if (dx === 0 && dy === 0) return
      const joint = drag.fig.joints[drag.jointIndex]
      const k = 0.009
      const up = new THREE.Vector3(0, 1, 0).applyQuaternion(camera.quaternion)
      const right = new THREE.Vector3(1, 0, 0).applyQuaternion(camera.quaternion)
      const qWorld = new THREE.Quaternion()
        .setFromAxisAngle(up, dx * k)
        .multiply(new THREE.Quaternion().setFromAxisAngle(right, -dy * k))
      drag.fig.rotateJointWorld(joint, qWorld)
      drag.lastX = ev.clientX
      drag.lastY = ev.clientY
      markDirty()
    }
    const endDrag = () => {
      if (engine.drag) {
        engine.drag = null
        controls.enabled = true
        markDirty()
      }
    }
    // capture: true 保证关节拖拽抢在 OrbitControls 之前
    renderer.domElement.addEventListener('pointerdown', onPointerDown, { capture: true })
    renderer.domElement.addEventListener('pointermove', onPointerMove)
    renderer.domElement.addEventListener('pointerup', endDrag)
    renderer.domElement.addEventListener('pointercancel', endDrag)

    // 加载模型模板；人模的创建/增减统一交给下方「面板 → 引擎」同步 effect
    loadFigureTemplate()
      .then((template) => {
        if (engineRef.current !== engine) return // 组件已卸载
        engine.template = template
        setReady(true)
        engine.dirty = true
        // 开发期调试钩子（生产构建不含）：姿势与交互校准用
        if (import.meta.env.DEV) {
          ;(window as unknown as Record<string, unknown>).__teachingEngine = engine
        }
      })
      .catch((err) => {
        console.error('教学演示模型加载失败', err)
        setLoadError('人模模型加载失败，请检查网络后刷新重试')
      })

    return () => {
      cancelAnimationFrame(raf)
      ro.disconnect()
      controls.removeEventListener('change', onControlsChange)
      renderer.domElement.removeEventListener('pointerdown', onPointerDown, { capture: true } as EventListenerOptions)
      renderer.domElement.removeEventListener('pointermove', onPointerMove)
      renderer.domElement.removeEventListener('pointerup', endDrag)
      renderer.domElement.removeEventListener('pointercancel', endDrag)
      controls.dispose()
      engine.figs.forEach((f) => f.dispose(scene))
      ground.geometry.dispose()
      ;(ground.material as THREE.Material).dispose()
      grid.geometry.dispose()
      ;(grid.material as THREE.Material).dispose()
      renderer.dispose()
      host.removeChild(renderer.domElement)
      engineRef.current = null
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [webglOk])

  // 「面板 → 引擎」同步：人模增减 + 配色/显示开关/关节大小/显示模式。模板就绪或任一面板值变化时整批对齐
  useEffect(() => {
    const e = engineRef.current
    if (!e || !ready || !e.template) return
    while (e.figs.length < figCount) {
      const fig = new FigureRig(e.template, BODY_COLORS[e.figs.length % BODY_COLORS.length], 0x38bdf8)
      e.scene.add(fig.root, fig.lines)
      fig.spheres.forEach((s) => e.scene.add(s))
      fig.stickBones.forEach((b) => e.scene.add(b))
      e.figs.push(fig)
    }
    while (e.figs.length > figCount) e.figs.pop()?.dispose(e.scene)
    layoutFigs()
    const accent = new THREE.Color(accentHex)
    const dim = new THREE.Color(DIM_COLOR)
    e.figs.forEach((f, i) => {
      f.setSelection(i === selectedFig, accent, dim)
      f.setOverlayVisible(showLines, showJoints)
      f.setJointScale(jointScale)
      f.setStickMode(stickMode)
    })
    markDirty()
  }, [figCount, selectedFig, accentHex, showLines, showJoints, jointScale, stickMode, ready, layoutFigs, markDirty])

  // 自测辅助（PRD 4.18 验收）：?pose=<key> 直接给人物一套预设动作
  const poseAppliedRef = useRef(false)
  useEffect(() => {
    const e = engineRef.current
    if (!e || !ready || poseAppliedRef.current) return
    poseAppliedRef.current = true
    const key = new URLSearchParams(window.location.search).get('pose')
    const preset = POSE_PRESETS.find((p) => p.key === key)
    if (preset && e.figs[0]) {
      e.figs[0].applyPose(e.figs[0].buildPose(preset.joints))
      markDirty()
    }
  }, [ready, markDirty])

  /** 全屏（同活动页口径：Fullscreen API，Esc/再点退出；不支持的浏览器不渲染按钮） */
  const toggleFullscreen = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => undefined)
    else hostRef.current?.requestFullscreen().catch(() => undefined)
  }
  useEffect(() => {
    const sync = () => setFullscreen(!!document.fullscreenElement)
    document.addEventListener('fullscreenchange', sync)
    return () => document.removeEventListener('fullscreenchange', sync)
  }, [])
  const fullscreenSupported = typeof hostRef.current?.requestFullscreen === 'function'

  /** 姿态过渡：人物一 从当前姿势 → 人物二姿势，往返循环 */
  const startPlay = () => {
    const e = engineRef.current
    if (!e || e.figs.length < 2) return
    const from = e.figs[0].snapshot()
    const to = e.figs[1].snapshot()
    if (prefersReduced) {
      e.figs[0].applyPose(to)
      markDirty()
      return
    }
    e.play = { from, to, t0: performance.now(), dir: 1 }
    setPlaying(true)
    markDirty()
  }
  const stopPlay = () => {
    const e = engineRef.current
    if (e?.play) e.play = null
    setPlaying(false)
    markDirty()
  }

  const applyPreset = (key: string) => {
    const e = engineRef.current
    const fig = e?.figs[selectedFig]
    const preset = POSE_PRESETS.find((p) => p.key === key)
    if (!fig || !preset) return
    stopPlay()
    fig.applyPose(fig.buildPose(preset.joints))
    markDirty()
  }

  const downloadShot = () => {
    const e = engineRef.current
    if (!e) return
    // 不开 preserveDrawingBuffer：取像素前当场补渲染一帧即可
    e.renderer.render(e.scene, e.camera)
    const url = e.renderer.domElement.toDataURL('image/png')
    const a = document.createElement('a')
    a.href = url
    a.download = `教学演示-${new Date().toISOString().slice(0, 10)}.png`
    a.click()
  }

  const resetAll = () => {
    const e = engineRef.current
    if (!e) return
    stopPlay()
    e.figs.forEach((f) => f.resetPose())
    e.camera.position.copy(CAMERA_HOME.pos)
    e.controls.target.copy(CAMERA_HOME.target)
    setFigCount(1)
    setSelectedFig(0)
    markDirty()
  }

  if (!webglOk) {
    return (
      <Card className="teaching-page-fallback">
        <Alert type="warning" showIcon message="当前浏览器不支持 3D 显示" description="教学演示需要浏览器的 WebGL 能力，请更换现代浏览器（Chrome / Edge / Safari 最新版）后访问。" />
      </Card>
    )
  }

  return (
    <div className="teaching-page">
      <Card className="teaching-panel" title="教学演示" size="small">
        <div className="teaching-panel-body">
          <div className="teaching-row">
            <span className="teaching-label">当前人物</span>
            <Segmented
              size="small"
              value={selectedFig}
              onChange={(v) => setSelectedFig(v as number)}
              options={FIGURE_LABELS.slice(0, figCount).map((label, i) => ({ label, value: i }))}
            />
          </div>
          <div className="teaching-row">
            <span className="teaching-label">人物数量</span>
            <Slider min={1} max={5} value={figCount} onChange={(v) => { setFigCount(v); if (selectedFig >= v) setSelectedFig(v - 1) }} style={{ flex: 1 }} marks={{ 1: '1', 5: '5' }} />
          </div>

          <Divider plain className="teaching-divider">显示设置</Divider>
          <div className="teaching-row">
            <span className="teaching-label">显示模式</span>
            <Segmented
              size="small"
              value={stickMode ? 'stick' : 'mannequin'}
              onChange={(v) => setStickMode(v === 'stick')}
              options={[{ label: '人模', value: 'mannequin' }, { label: '火柴人', value: 'stick' }]}
            />
          </div>
          <div className="teaching-row">
            <span className="teaching-label">显示肢体线条</span>
            <Switch size="small" checked={showLines} onChange={(v) => { setShowLines(v); engineRef.current?.figs.forEach((f) => f.setOverlayVisible(v, showJoints)); markDirty() }} />
          </div>
          <div className="teaching-row">
            <span className="teaching-label">显示关节点</span>
            <Switch size="small" checked={showJoints} onChange={(v) => { setShowJoints(v); engineRef.current?.figs.forEach((f) => f.setOverlayVisible(showLines, v)); markDirty() }} />
          </div>
          <div className="teaching-row">
            <span className="teaching-label">骨骼颜色</span>
            <ColorPicker size="small" value={accentHex} onChange={(c) => setAccentHex(c.toHexString())} disabledAlpha />
          </div>
          <div className="teaching-row">
            <span className="teaching-label">关节大小</span>
            <Slider min={0.5} max={2} step={0.1} value={jointScale} onChange={(v) => { setJointScale(v); engineRef.current?.figs.forEach((f) => f.setJointScale(v)); markDirty() }} style={{ flex: 1 }} />
          </div>

          <Divider plain className="teaching-divider">预设动作（套用到当前人物）</Divider>
          <div className="teaching-preset-grid">
            {POSE_PRESETS.map((p) => (
              <Button key={p.key} size="small" onClick={() => applyPreset(p.key)}>{p.label}</Button>
            ))}
          </div>

          <Divider plain className="teaching-divider">姿态过渡</Divider>
          <Typography.Paragraph type="secondary" className="teaching-hint">
            先分别摆好人物一（起始）与人物二（目标）的姿势，点播放后人物一会在两个姿势间往返演示动作轨迹。
          </Typography.Paragraph>
          <Space>
            <Button size="small" type="primary" icon={<PlayCircleOutlined />} onClick={startPlay} disabled={figCount < 2 || playing}>播放过渡</Button>
            <Button size="small" icon={<PauseCircleOutlined />} onClick={stopPlay} disabled={!playing}>停止</Button>
          </Space>

          <Divider plain className="teaching-divider">操作</Divider>
          <Space wrap>
            <Button size="small" icon={<DownloadOutlined />} onClick={downloadShot} disabled={!ready}>下载截图</Button>
            <Tooltip title="恢复全部人模初始站姿与默认视角">
              <Button size="small" icon={<RedoOutlined />} onClick={resetAll} disabled={!ready}>重置模型</Button>
            </Tooltip>
          </Space>
          <Typography.Paragraph type="secondary" className="teaching-hint">
            在场景里直接拖动关节摆姿势；空白处拖动旋转视角、滚轮缩放、右键平移。
          </Typography.Paragraph>
        </div>
      </Card>

      <div className={`teaching-scene ${fullscreen ? 'is-fullscreen' : ''}`} ref={hostRef}>
        {!ready && !loadError && (
          <div className="teaching-loading"><Spin tip="正在加载 3D 人模…" /></div>
        )}
        {loadError && <Alert className="teaching-load-error" type="error" showIcon message={loadError} />}
        {fullscreenSupported && (
          <Button
            className="teaching-fullscreen-btn"
            size="small"
            icon={fullscreen ? <FullscreenExitOutlined /> : <FullscreenOutlined />}
            onClick={toggleFullscreen}
          >
            {fullscreen ? '退出全屏' : '全屏'}
          </Button>
        )}
      </div>
    </div>
  )
}
