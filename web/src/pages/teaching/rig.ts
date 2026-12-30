/** 教学演示（FR-20，PRD 4.18，v2.4.0）：3D 人模装载、关节表与姿态存取。
 *  模型为 Khronos 样例 RiggedFigure（CC-BY 4.0，署名见 public/models/LICENSE.md），
 *  19 个受控大关节足够摆跆拳道动作。姿态 = 受控骨骼「局部四元数」快照：
 *  拖拽、预设、过渡播放都改这份快照，逐关节 slerp 即姿态插值 */
import * as THREE from 'three'
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js'
import { clone as skeletonClone } from 'three/examples/jsm/utils/SkeletonUtils.js'

export const MODEL_URL = '/models/rigged-figure.glb'

/** 受控关节表：name 对应模型骨骼名（见资产层级），label 为面板中文名 */
export const JOINT_DEFS: { name: string; label: string }[] = [
  { name: 'torso_joint_1', label: '腰' },
  { name: 'torso_joint_2', label: '脊柱' },
  { name: 'torso_joint_3', label: '胸' },
  { name: 'neck_joint_1', label: '颈' },
  { name: 'neck_joint_2', label: '头' },
  { name: 'arm_joint_L_1', label: '左肩' },
  { name: 'arm_joint_L_2', label: '左肘' },
  { name: 'arm_joint_L_3', label: '左腕' },
  { name: 'arm_joint_R_1', label: '右肩' },
  { name: 'arm_joint_R_2', label: '右肘' },
  { name: 'arm_joint_R_3', label: '右腕' },
  { name: 'leg_joint_L_1', label: '左髋' },
  { name: 'leg_joint_L_2', label: '左膝' },
  { name: 'leg_joint_L_3', label: '左踝' },
  { name: 'leg_joint_L_5', label: '左脚尖' },
  { name: 'leg_joint_R_1', label: '右髋' },
  { name: 'leg_joint_R_2', label: '右膝' },
  { name: 'leg_joint_R_3', label: '右踝' },
  { name: 'leg_joint_R_5', label: '右脚尖' },
]

/** 姿态：骨骼名 → 局部四元数（绝对值，rest 已含在内） */
export type Pose = Record<string, THREE.Quaternion>

/** 照片识别出的关键点（v2.8.0，PRD 4.18 规则 12）：MediaPipe 口径——
 *  lm 为归一化图像坐标，world 为以髋中为原点的三维坐标（米）；坐标轴 x 向右、y 向下、z 越小越靠近相机 */
export interface PoseLandmark {
  x: number
  y: number
  z: number
  visibility?: number
}

export interface PhotoFitOptions {
  /** 左右互换（模型偶尔把左右认反） */
  mirror?: boolean
  /** 可见度阈值：任一端低于它的骨骼段不动，保持套用前姿势 */
  minVis?: number
}

export interface PhotoFitResult {
  /** 因可见度不足没动的受控关节名（保持套用前姿势），供面板提示与标黄 */
  skipped: string[]
  /** 肩肘腕髋膝踝 12 个关键点的平均可见度 */
  meanVis: number
}

/** MediaPipe 33 个关键点里用到的下标（左右为解剖左右） */
export const MP = {
  nose: 0, lEar: 7, rEar: 8, lSh: 11, rSh: 12, lEl: 13, rEl: 14, lWr: 15, rWr: 16,
  lPinky: 17, rPinky: 18, lIndex: 19, rIndex: 20, lHip: 23, rHip: 24, lKnee: 25, rKnee: 26,
  lAnkle: 27, rAnkle: 28, lFoot: 31, rFoot: 32,
} as const

/** MediaPipe 世界坐标 → 本页世界系（rest 面朝 +Z、上 +Y、左 +X；照片相机即默认机位）：
 *  x 不变、y 取反（图像 y 向下）、z 取反（MediaPipe 的 z 越大越远，本页 −Z 才是远离相机） */
function toRig(v: PoseLandmark): THREE.Vector3 {
  return new THREE.Vector3(v.x, -v.y, -v.z)
}

/** 由双肩连线（优先：基线宽、更稳）与双髋连线推人物整体朝向（度，0 = 面朝 +Z，与 setPlacement 同口径）。
 *  「人物左侧 × 躯干轴」= 面朝方向，取其在地面上的偏航；两条线都不够可见时返回 null */
export function facingDegFromLandmarks(lm: PoseLandmark[], minVis = 0.5): number | null {
  const vis = (i: number) => lm[i]?.visibility ?? 0
  const shouldersOk = vis(MP.lSh) >= minVis && vis(MP.rSh) >= minVis
  const hipsOk = vis(MP.lHip) >= minVis && vis(MP.rHip) >= minVis
  if (!shouldersOk && !hipsOk) return null
  const mid = (a: number, b: number) => toRig(lm[a]).add(toRig(lm[b])).multiplyScalar(0.5)
  const up = shouldersOk && hipsOk ? mid(MP.lSh, MP.rSh).sub(mid(MP.lHip, MP.rHip)).normalize() : new THREE.Vector3(0, 1, 0)
  const yawOf = (l: number, r: number) => {
    const fwd = new THREE.Vector3().crossVectors(toRig(lm[l]).sub(toRig(lm[r])), up)
    const len = Math.hypot(fwd.x, fwd.z)
    if (len < 1e-6) return null
    return Math.atan2(fwd.x / len, fwd.z / len)
  }
  const yaws = [shouldersOk ? yawOf(MP.lSh, MP.rSh) : null, hipsOk ? yawOf(MP.lHip, MP.rHip) : null].filter((y): y is number => y != null)
  if (!yaws.length) return null
  // 圆周平均：两条线各给一个偏航，取合成向量方向（-179° 与 179° 不会平均成 0°）
  const sx = yaws.reduce((s, y) => s + Math.sin(y), 0)
  const sy = yaws.reduce((s, y) => s + Math.cos(y), 0)
  const deg = THREE.MathUtils.radToDeg(Math.atan2(sx, sy))
  return (deg + 360) % 360
}

/** 标准身高（米）：所有实例归一化到同一高度，脚底落在 y=0 */
const FIGURE_HEIGHT = 1.7

/** 链尾关节「末端跟随」探出长度（米）：腕→手尖、头→头顶、脚尖→趾尖 */
const LEAF_END_OFFSET = 0.08

/** 躯干立体盒（v2.7.0，PRD 4.18 规则 11）：三圈 × 四角 = 12 点，依次为上圈（挂胸骨）、中圈（挂脊柱骨）、
 *  下圈（挂腰骨）。圈心与宽度取 rest 时的世界坐标（双肩中点 / 双髋中点），再转进各挂接骨骼的局部系——
 *  骨骼局部轴并不沿解剖方向（见下方 nose 注释），只有「rest 世界坐标 → local」这条路可靠。
 *  腰骨是四肢根骨的父级，所以下圈永远与髋线一致、上圈与肩线一致：肩相对髋一扭转，上下圈错开、盒子拧起 */
const TORSO_RING_BONES = ['torso_joint_3', 'torso_joint_2', 'torso_joint_1']
/** 上圈比双肩宽出的量（米）：把手落在肩关节球外侧，不与拖手臂的肩球重叠 */
const TOP_RING_MARGIN = 0.03
const BOTTOM_RING_MARGIN = 0.015
/** 盒子前后半深 = 半宽 × 该比例 */
const BOX_DEPTH_RATIO = 0.6
/** 火柴人模式头型球半径（米） */
const HEAD_BALL_RADIUS = 0.1
/** 四角的顺序：0 前左、1 前右、2 后右、3 后左（rest 世界系：左 = +X、前 = +Z） */
const CORNER_SIGNS: [number, number][] = [[1, 1], [-1, 1], [-1, -1], [1, -1]]
/** 盒棱端点对（角下标）：三圈各 4 条圈边 + 四角各 2 段竖棱 = 20 段 */
const EDGE_PAIRS = (() => {
  const p: number[] = []
  for (let r = 0; r < 3; r++) for (let k = 0; k < 4; k++) p.push(r * 4 + k, r * 4 + ((k + 1) % 4))
  for (let s = 0; s < 2; s++) for (let k = 0; k < 4; k++) p.push(s * 4 + k, (s + 1) * 4 + k)
  return p
})()
const TORSO_CORE = new Set(['torso_joint_1', 'torso_joint_2', 'torso_joint_3'])
/** 把手颜色：暖黄，与强调色关节球区分 */
const HANDLE_COLOR = '#FFD166'

/** 加载模板并归一化（身高 1.7、脚底贴地）。返回的根节点供 SkeletonUtils.clone 复制多具 */
export async function loadFigureTemplate(): Promise<THREE.Object3D> {
  const gltf = await new GLTFLoader().loadAsync(MODEL_URL)
  const model = gltf.scene
  const box = new THREE.Box3().setFromObject(model)
  const size = new THREE.Vector3()
  box.getSize(size)
  const scale = FIGURE_HEIGHT / (size.y || 1)
  model.scale.setScalar(scale)
  model.position.y = -box.min.y * scale
  const wrap = new THREE.Group()
  wrap.add(model)
  return wrap
}

export type JointInfo = { name: string; label: string; bone: THREE.Bone }

let sharedSphereGeo: THREE.SphereGeometry | null = null
function sphereGeo() {
  if (!sharedSphereGeo) sharedSphereGeo = new THREE.SphereGeometry(0.03, 16, 12)
  return sharedSphereGeo
}

let sharedCylGeo: THREE.CylinderGeometry | null = null
function cylGeo() {
  // 单位圆柱（半径/高都是 1），实例上按「半径, 段长, 半径」缩放
  if (!sharedCylGeo) sharedCylGeo = new THREE.CylinderGeometry(1, 1, 1, 10)
  return sharedCylGeo
}

const _v = new THREE.Vector3()
const _a = new THREE.Vector3()
const _b = new THREE.Vector3()
const WHITE = new THREE.Color(0xffffff)

/** 一具人模：克隆实例 + 受控关节 + 骨骼线/关节球 X 光叠加 */
export class FigureRig {
  readonly root: THREE.Object3D
  readonly joints: JointInfo[] = []
  readonly restPose: Pose = {}
  /** 各关节父骨骼的 rest 世界四元数：预设动作的世界系增量经它共轭转到局部系 */
  private readonly parentRestWorld = new Map<string, THREE.Quaternion>()
  /** 受控关节的「链下第一个受控关节」：name → 其末端跟随点对应的子关节 */
  private readonly controlledChild = new Map<string, JointInfo>()
  /** 每个受控关节的最近受控祖先：「抓球跟手」要旋转的关节 */
  private readonly controlledAncestor = new Map<string, JointInfo>()
  private readonly current: Pose = {}
  private readonly bodyMats: THREE.MeshStandardMaterial[] = []
  private readonly bodyMeshes: THREE.Mesh[] = []
  private readonly segs: [THREE.Bone, THREE.Bone][] = []
  readonly lineMat: THREE.LineBasicMaterial
  readonly jointMat: THREE.MeshBasicMaterial
  readonly lines: THREE.LineSegments
  readonly spheres: THREE.Mesh[] = []
  /** 火柴人模式：每段骨骼一根加粗圆柱（体块隐藏时显示） */
  readonly stickMat: THREE.MeshStandardMaterial
  readonly stickBones: THREE.Mesh[] = []
  /** 头部朝向鼻锥（两种显示模式都显示） */
  nose: THREE.Mesh | null = null
  /** 火柴人模式头型球（v2.7.0，挂头骨） */
  readonly headBall: THREE.Mesh
  /** 躯干立体盒（v2.7.0）：半透明盒面（下标 0 = 前 / 右 / 后 / 左四面与上下底，1 材质 = 正面） */
  readonly torsoBox: THREE.Mesh
  readonly torsoBoxEdges: THREE.LineSegments
  private readonly boxSideMat: THREE.MeshStandardMaterial
  private readonly boxFrontMat: THREE.MeshStandardMaterial
  /** 三圈十二角的挂接骨骼局部坐标（米，含模型缩放）：[圈][角] */
  private readonly ringLocal: THREE.Vector3[][] = []
  private readonly ringBones: THREE.Bone[] = []
  private readonly cornersWs = new Float32Array(36)
  /** 胸部把手（v2.7.0）：上圈四边中点，场景级圆球，位置逐帧对齐（同关节球做法） */
  readonly handles: THREE.Mesh[] = []
  readonly handleMat: THREE.MeshBasicMaterial
  private readonly handleLocal: THREE.Vector3[] = []
  private stickMode = false
  private torsoBoxOn = true
  private showJoints = true
  /** 各段骨骼杆是否属于被躯干盒取代的腰→脊柱、脊柱→胸两段 */
  private readonly torsoStick: boolean[] = []
  /** 头骨局部系里的「面朝」方向（rest 时世界 +Z）：照片拟合用它对齐头部转向 */
  private readonly headFaceLocal = new THREE.Vector3(0, 0, 1)
  /** 是否有关节处于「照片没认准」的标黄态 */
  private warned = false

  constructor(template: THREE.Object3D, bodyColor: number, accent: number) {
    this.root = skeletonClone(template)
    // 模板材质是共享实例，逐具换色必须 clone；统一哑光质感
    this.root.traverse((o) => {
      const mesh = o as THREE.Mesh
      if (!mesh.material) return
      this.bodyMeshes.push(mesh)
      const mats = Array.isArray(mesh.material) ? mesh.material : [mesh.material]
      const cloned = mats.map((m) => {
        const c = (m as THREE.MeshStandardMaterial).clone()
        c.color.set(bodyColor)
        c.roughness = 0.55
        c.metalness = 0.05
        if ('castShadow' in o) o.castShadow = true
        return c
      })
      mesh.material = Array.isArray(mesh.material) ? cloned : cloned[0]
      this.bodyMats.push(...(cloned as THREE.MeshStandardMaterial[]))
    })
    const byName = new Map<string, THREE.Bone>()
    this.root.traverse((o) => {
      if ((o as THREE.Bone).isBone) byName.set(o.name, o as THREE.Bone)
    })
    for (const def of JOINT_DEFS) {
      const bone = byName.get(def.name)
      if (!bone) continue
      this.joints.push({ name: def.name, label: def.label, bone })
      this.restPose[def.name] = bone.quaternion.clone()
      this.current[def.name] = bone.quaternion.clone()
    }
    // 刚克隆完即处于 rest，此时父骨骼的世界四元数就是 rest 基准（缩放不影响四元数）
    this.root.updateMatrixWorld(true)
    for (const j of this.joints) {
      this.parentRestWorld.set(j.name, j.bone.parent!.getWorldQuaternion(new THREE.Quaternion()))
    }
    // 骨骼线段：受控关节 → 其受控父级
    const jointBones = new Set(this.joints.map((j) => j.bone))
    for (const j of this.joints) {
      let p: THREE.Object3D | null = j.bone.parent
      while (p && !(p as THREE.Bone).isBone) p = p.parent
      if (p && jointBones.has(p as THREE.Bone)) this.segs.push([p as THREE.Bone, j.bone])
    }
    // 「末端跟随」（v2.6.0）：每个受控关节挂到最近的受控祖先名下，首个生效——
    // 主干链（脊柱）先于手臂处理，胸的跟随点定为颈而不是肩
    for (const j of this.joints) {
      let p: THREE.Object3D | null = j.bone.parent
      while (p && !jointBones.has(p as THREE.Bone)) p = p.parent
      if (p) {
        const anc = p as THREE.Bone
        this.controlledAncestor.set(j.name, this.joints.find((x) => x.bone === anc)!)
        if (!this.controlledChild.has(anc.name)) this.controlledChild.set(anc.name, j)
      }
    }
    this.lineMat = new THREE.LineBasicMaterial({ color: accent, depthTest: false, transparent: true, opacity: 0.85 })
    this.jointMat = new THREE.MeshBasicMaterial({ color: accent, depthTest: false, transparent: true, opacity: 0.95 })
    const geo = new THREE.BufferGeometry()
    geo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(this.segs.length * 6), 3))
    this.lines = new THREE.LineSegments(geo, this.lineMat)
    this.lines.renderOrder = 10
    this.lines.frustumCulled = false
    for (let i = 0; i < this.joints.length; i++) {
      const s = new THREE.Mesh(sphereGeo(), this.jointMat)
      s.renderOrder = 11
      s.frustumCulled = false
      this.spheres.push(s)
    }
    // 火柴人骨骼杆：与线段同一批父子对，单位圆柱按段长/朝向逐帧摆位
    this.stickMat = new THREE.MeshStandardMaterial({ color: new THREE.Color(accent).lerp(new THREE.Color(0xffffff), 0.25), roughness: 0.6, metalness: 0.05 })
    for (let i = 0; i < this.segs.length; i++) {
      const m = new THREE.Mesh(cylGeo(), this.stickMat)
      m.visible = false
      m.castShadow = true
      m.frustumCulled = false
      this.stickBones.push(m)
    }
    // 朝向标（鼻锥）：挂在头骨上、指向模型面朝方向（-Z），正反面一眼可辨。
    // 用头骨 rest 世界四元数把「世界系面朝方向」转进骨骼局部系再固定，随头部转动；
    // 锥体要探出头盒之外才看得见
    const head = byName.get('neck_joint_2')
    if (head) {
      this.nose = new THREE.Mesh(new THREE.ConeGeometry(0.026, 0.09, 12), this.stickMat)
      const headRestWorld = head.getWorldQuaternion(new THREE.Quaternion())
      const faceWorld = new THREE.Vector3(0, 0, 1)
      const faceLocal = faceWorld.applyQuaternion(headRestWorld.clone().invert())
      this.headFaceLocal.copy(faceLocal)
      this.nose.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), faceLocal)
      // 头骨局部 +Y 沿颈到头顶延伸，原点上抬到头中部、沿面朝方向探出头盒
      this.nose.position.copy(faceLocal).multiplyScalar(0.12).add(new THREE.Vector3(0, 0.05, 0))
      this.nose.castShadow = true
      head.add(this.nose)
    }

    // ── 火柴人头型球（v2.7.0）：挂头骨、沿头骨局部 +Y 抬到头中部。半径按世界尺寸给定，
    //    除以头骨世界缩放才是局部值（模型整体被归一化缩放过） ──
    const headScale = head ? head.getWorldScale(new THREE.Vector3()).x || 1 : 1
    this.headBall = new THREE.Mesh(new THREE.SphereGeometry(HEAD_BALL_RADIUS / headScale, 20, 14), this.stickMat)
    this.headBall.position.set(0, 0.055, 0)
    this.headBall.castShadow = true
    if (head) head.add(this.headBall)

    // ── 躯干立体盒（v2.7.0）：圈心取 rest 世界坐标的双肩 / 双髋中点，再转进挂接骨骼的局部系 ──
    const shL = byName.get('arm_joint_L_1')!.getWorldPosition(new THREE.Vector3())
    const shR = byName.get('arm_joint_R_1')!.getWorldPosition(new THREE.Vector3())
    const hipL = byName.get('leg_joint_L_1')!.getWorldPosition(new THREE.Vector3())
    const hipR = byName.get('leg_joint_R_1')!.getWorldPosition(new THREE.Vector3())
    const topCenter = shL.clone().add(shR).multiplyScalar(0.5)
    const botCenter = hipL.clone().add(hipR).multiplyScalar(0.5)
    const centers = [topCenter, topCenter.clone().add(botCenter).multiplyScalar(0.5), botCenter]
    const halfW = [shL.distanceTo(shR) / 2 + TOP_RING_MARGIN, 0, hipL.distanceTo(hipR) / 2 + BOTTOM_RING_MARGIN]
    halfW[1] = (halfW[0] + halfW[2]) / 2
    const boxGeo = new THREE.BufferGeometry()
    boxGeo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(36), 3))
    // 正面（角 0→1 那一面）单独成组用亮色材质；双面材质所以不纠结绕序
    const front: number[] = []
    const rest: number[] = []
    for (let s = 0; s < 2; s++) {
      for (let k = 0; k < 4; k++) {
        const a = s * 4 + k
        const b = s * 4 + ((k + 1) % 4)
        const c = (s + 1) * 4 + ((k + 1) % 4)
        const d = (s + 1) * 4 + k
        ;(k === 0 ? front : rest).push(a, b, c, a, c, d)
      }
    }
    rest.push(0, 2, 1, 0, 3, 2, 8, 9, 10, 8, 10, 11)
    boxGeo.setIndex([...front, ...rest])
    boxGeo.addGroup(0, front.length, 1)
    boxGeo.addGroup(front.length, rest.length, 0)
    this.boxSideMat = new THREE.MeshStandardMaterial({ transparent: true, opacity: 0.2, depthWrite: false, roughness: 0.6, metalness: 0.05, side: THREE.DoubleSide })
    this.boxFrontMat = new THREE.MeshStandardMaterial({ transparent: true, opacity: 0.5, depthWrite: false, roughness: 0.6, metalness: 0.05, side: THREE.DoubleSide })
    this.torsoBox = new THREE.Mesh(boxGeo, [this.boxSideMat, this.boxFrontMat])
    this.torsoBox.frustumCulled = false
    const edgeGeo = new THREE.BufferGeometry()
    edgeGeo.setAttribute('position', new THREE.BufferAttribute(new Float32Array(EDGE_PAIRS.length * 3), 3))
    // 盒棱共用骨骼线材质：同款 X 光叠加，选中变色也自动跟随
    this.torsoBoxEdges = new THREE.LineSegments(edgeGeo, this.lineMat)
    this.torsoBoxEdges.renderOrder = 10
    this.torsoBoxEdges.frustumCulled = false
    TORSO_RING_BONES.forEach((name, r) => {
      const bone = byName.get(name)
      if (!bone) return
      this.ringBones[r] = bone
      const halfD = halfW[r] * BOX_DEPTH_RATIO
      this.ringLocal[r] = CORNER_SIGNS.map(([sx, sz]) =>
        bone.worldToLocal(new THREE.Vector3(centers[r].x + sx * halfW[r], centers[r].y, centers[r].z + sz * halfD)))
    })
    // 被躯干盒取代的两段骨骼杆（腰→脊柱、脊柱→胸）；颈段与四肢照旧
    this.torsoStick = this.segs.map(([a, b]) => TORSO_CORE.has(a.name) && TORSO_CORE.has(b.name))

    // ── 胸部把手：上圈四边中点（前 / 右 / 后 / 左） ──
    this.handleMat = new THREE.MeshBasicMaterial({ color: HANDLE_COLOR, depthTest: false, transparent: true, opacity: 0.95 })
    for (let k = 0; k < 4; k++) {
      const m = new THREE.Mesh(sphereGeo(), this.handleMat)
      m.renderOrder = 11
      m.frustumCulled = false
      this.handles.push(m)
    }
    const topRing = this.ringLocal[0]
    if (topRing) {
      for (let k = 0; k < 4; k++) this.handleLocal.push(topRing[k].clone().add(topRing[(k + 1) % 4]).multiplyScalar(0.5))
    }
    this.applyVisibility()
  }

  /** 当前姿态快照（过渡的 from/to 都用它） */
  snapshot(): Pose {
    const p: Pose = {}
    for (const j of this.joints) p[j.name] = this.current[j.name].clone()
    return p
  }

  applyPose(p: Pose) {
    for (const j of this.joints) {
      const q = p[j.name]
      if (!q) continue
      j.bone.quaternion.copy(q)
      this.current[j.name].copy(q)
    }
    this.clearJointWarnings()
  }

  resetPose() {
    this.applyPose(this.restPose)
  }

  /** 拖拽后把骨骼实际四元数同步进 current（拖拽直接改 bone.quaternion） */
  commitCurrent() {
    for (const j of this.joints) this.current[j.name].copy(j.bone.quaternion)
  }

  /** 在某关节上叠加一个「世界系」旋转增量：经父级四元数共轭转回骨骼局部系，
   *  这样拖动手感始终跟手（往哪边拖关节就往哪边转），与骨骼自身朝向无关。
   *  注意 invert() 是原地反转——共轭两侧要用同一个 P，先克隆出逆再乘 */
  rotateJointWorld(joint: JointInfo, qWorld: THREE.Quaternion) {
    const parentQuat = joint.bone.parent!.getWorldQuaternion(new THREE.Quaternion())
    const inv = parentQuat.clone().invert()
    const local = inv.multiply(qWorld).multiply(parentQuat)
    joint.bone.quaternion.premultiply(local)
    this.current[joint.name].copy(joint.bone.quaternion)
    this.clearJointWarnings()
  }

  /** 姿态插值（姿态过渡播放）：逐关节 slerp 后写回 current */
  lerpPose(from: Pose, to: Pose, t: number) {
    for (const j of this.joints) {
      const a = from[j.name]
      const b = to[j.name]
      if (!a || !b) continue
      j.bone.quaternion.slerpQuaternions(a, b, t)
    }
    this.commitCurrent()
  }

  /** 由「rest + 各关节世界系欧拉增量（度）」构建绝对姿态，预设动作数据用它落地。
   *  世界系约定（RiggedFigure 经 Z_UP 修正后）：面朝 +Z、上 +Y、左 +X；
   *  X=前后俯仰、Y=左右转身、Z=侧向抬落。增量经父骨骼 rest 世界四元数共轭
   *  转到骨骼局部系并前乘：Q' = P⁻¹·D·P·rest（与拖拽 rotateJointWorld 同一套约定） */
  buildPose(defs: Record<string, [number, number, number]>): Pose {
    const p: Pose = {}
    const e = new THREE.Euler()
    for (const j of this.joints) {
      const q = this.restPose[j.name].clone()
      const d = defs[j.name]
      if (d) {
        e.set(THREE.MathUtils.degToRad(d[0]), THREE.MathUtils.degToRad(d[1]), THREE.MathUtils.degToRad(d[2]), 'XYZ')
        const D = new THREE.Quaternion().setFromEuler(e)
        const P = this.parentRestWorld.get(j.name)!
        const inv = P.clone().invert()
        q.copy(inv.multiply(D).multiply(P)).multiply(this.restPose[j.name])
      }
      p[j.name] = q
    }
    return p
  }

  /** 当前关节的世界系欧拉增量（度）：由局部四元数反解 D = P·q·rest⁻¹·P⁻¹（buildPose 的逆），
   *  供面板「关节数值」显示与编辑，数值口径与 poses.ts 预设一致 */
  getJointDelta(name: string): [number, number, number] | null {
    const q = this.current[name]
    const P = this.parentRestWorld.get(name)
    const rest = this.restPose[name]
    if (!q || !P || !rest) return null
    const D = P.clone().multiply(q).multiply(rest.clone().invert()).multiply(P.clone().invert())
    const e = new THREE.Euler().setFromQuaternion(D, 'XYZ')
    return [THREE.MathUtils.radToDeg(e.x), THREE.MathUtils.radToDeg(e.y), THREE.MathUtils.radToDeg(e.z)]
  }

  /** 按世界系欧拉增量（度）直接设置关节（数值输入调整姿势），口径同 buildPose 单关节 */
  setJointDelta(name: string, d: [number, number, number]) {
    const j = this.joints.find((x) => x.name === name)
    const P = this.parentRestWorld.get(name)
    const rest = this.restPose[name]
    if (!j || !P || !rest) return
    const e = new THREE.Euler(
      THREE.MathUtils.degToRad(d[0]),
      THREE.MathUtils.degToRad(d[1]),
      THREE.MathUtils.degToRad(d[2]),
      'XYZ',
    )
    const D = new THREE.Quaternion().setFromEuler(e)
    const inv = P.clone().invert()
    const q = inv.multiply(D).multiply(P).multiply(rest)
    j.bone.quaternion.copy(q)
    this.current[name].copy(q)
    this.clearJointWarnings()
  }

  /** 站位与朝向（v2.5.0 双人攻防）：root 平移 + 绕 Y 旋转；朝向 0° = 面朝 +Z（默认机位正面） */
  setPlacement(posX: number, posZ: number, facingDeg: number) {
    this.root.position.set(posX, 0, posZ)
    this.root.rotation.y = THREE.MathUtils.degToRad(facingDeg)
  }

  /** 按骨骼名取关节信息 */
  jointByName(name: string): JointInfo | undefined {
    return this.joints.find((j) => j.name === name)
  }

  /** 拖拽「末端跟随」用：某关节下方那段肢体的末端。
   *  = 沿受控链往下的下一个受控关节；链尾关节（腕/头/脚尖）取骨骼局部 +Y 再探出一段 */
  trackedEndWorld(name: string, out: THREE.Vector3): THREE.Vector3 | null {
    const child = this.controlledChild.get(name)
    if (child) return child.bone.getWorldPosition(out)
    const self = this.jointByName(name)
    if (!self) return null
    self.bone.updateWorldMatrix(true, false)
    return self.bone.localToWorld(out.set(0, LEAF_END_OFFSET, 0))
  }

  /** 抓球跟手：被抓关节最近的受控祖先（旋转它让球跟随）；无祖先返回 null（根部关节） */
  nearestControlledAncestor(name: string): JointInfo | null {
    return this.controlledAncestor.get(name) ?? null
  }

  /** 渲染前把骨骼线/关节球/火柴人圆柱对齐到骨骼当前世界位 */
  updateOverlay() {
    const attr = this.lines.geometry.getAttribute('position') as THREE.BufferAttribute
    let k = 0
    for (const [a, b] of this.segs) {
      a.getWorldPosition(_v)
      attr.setXYZ(k++, _v.x, _v.y, _v.z)
      b.getWorldPosition(_v)
      attr.setXYZ(k++, _v.x, _v.y, _v.z)
    }
    attr.needsUpdate = true
    for (let i = 0; i < this.joints.length; i++) {
      this.joints[i].bone.getWorldPosition(_v)
      this.spheres[i].position.copy(_v)
    }
    // 火柴人模式下逐段摆位：不能拿 stickBones[0].visible 当开关——躯干盒开启时它正好是被隐藏的那段
    if (this.stickMode) {
      const dir = new THREE.Vector3()
      const up = new THREE.Vector3(0, 1, 0)
      for (let i = 0; i < this.segs.length; i++) {
        const [a, b] = this.segs[i]
        const pa = a.getWorldPosition(new THREE.Vector3())
        const pb = b.getWorldPosition(new THREE.Vector3())
        dir.subVectors(pb, pa)
        const len = dir.length() || 0.001
        this.stickBones[i].position.copy(pa).add(pb).multiplyScalar(0.5)
        this.stickBones[i].quaternion.setFromUnitVectors(up, dir.divideScalar(len))
        this.stickBones[i].scale.set(0.032, len, 0.032)
      }
    }
    if (this.torsoBox.visible) this.updateTorsoBox()
    if (this.handles[0]?.visible) {
      const chest = this.ringBones[0]
      if (chest) {
        chest.updateWorldMatrix(true, false)
        for (let k = 0; k < 4; k++) this.handles[k].position.copy(chest.localToWorld(_v.copy(this.handleLocal[k])))
      }
    }
  }

  /** 把十二角的世界坐标写进盒面与盒棱顶点缓冲 */
  private updateTorsoBox() {
    for (let r = 0; r < 3; r++) {
      const bone = this.ringBones[r]
      if (!bone) continue
      bone.updateWorldMatrix(true, false)
      for (let k = 0; k < 4; k++) {
        bone.localToWorld(_v.copy(this.ringLocal[r][k]))
        const o = (r * 4 + k) * 3
        this.cornersWs[o] = _v.x
        this.cornersWs[o + 1] = _v.y
        this.cornersWs[o + 2] = _v.z
      }
    }
    const pos = this.torsoBox.geometry.getAttribute('position') as THREE.BufferAttribute
    ;(pos.array as Float32Array).set(this.cornersWs)
    pos.needsUpdate = true
    const edge = this.torsoBoxEdges.geometry.getAttribute('position') as THREE.BufferAttribute
    const arr = edge.array as Float32Array
    for (let i = 0; i < EDGE_PAIRS.length; i++) {
      const s = EDGE_PAIRS[i] * 3
      arr[i * 3] = this.cornersWs[s]
      arr[i * 3 + 1] = this.cornersWs[s + 1]
      arr[i * 3 + 2] = this.cornersWs[s + 2]
    }
    edge.needsUpdate = true
  }

  /** 胸部把手的世界坐标（拖拽起点） */
  handleWorld(k: number, out: THREE.Vector3): THREE.Vector3 {
    const chest = this.ringBones[0]
    if (!chest) return out.set(0, 0, 0)
    chest.updateWorldMatrix(true, false)
    return chest.localToWorld(out.copy(this.handleLocal[k] ?? new THREE.Vector3()))
  }

  /** 躯干轴（髋中 → 肩中，世界系，单位向量）；肩髋重合时退化为竖直向上 */
  private torsoAxisWorld(out: THREE.Vector3): THREE.Vector3 {
    const shL = this.jointByName('arm_joint_L_1')?.bone
    const shR = this.jointByName('arm_joint_R_1')?.bone
    const hipL = this.jointByName('leg_joint_L_1')?.bone
    const hipR = this.jointByName('leg_joint_R_1')?.bone
    if (!shL || !shR || !hipL || !hipR) return out.set(0, 1, 0)
    shL.getWorldPosition(_v)
    shR.getWorldPosition(_a)
    _v.add(_a).multiplyScalar(0.5)
    hipL.getWorldPosition(_a)
    hipR.getWorldPosition(_b)
    _a.add(_b).multiplyScalar(0.5)
    out.subVectors(_v, _a)
    return out.lengthSq() < 1e-8 ? out.set(0, 1, 0) : out.normalize()
  }

  /** 躯干扭转角（度，v2.7.0）：肩线相对髋线绕躯干轴的夹角，由四个肢根关节的世界坐标算出，
   *  正数 = 肩向人物右侧转（左肩向前、右肩向后）。肩线 / 髋线先去掉沿躯干轴的分量再比夹角，
   *  弯腰、侧倾都不影响读数；只读姿态，不依赖面板口径 */
  getTorsoTwist(): number {
    const shL = this.jointByName('arm_joint_L_1')?.bone
    const shR = this.jointByName('arm_joint_R_1')?.bone
    const hipL = this.jointByName('leg_joint_L_1')?.bone
    const hipR = this.jointByName('leg_joint_R_1')?.bone
    if (!shL || !shR || !hipL || !hipR) return 0
    const axis = this.torsoAxisWorld(new THREE.Vector3())
    const S = shL.getWorldPosition(new THREE.Vector3()).sub(shR.getWorldPosition(new THREE.Vector3()))
    const H = hipL.getWorldPosition(new THREE.Vector3()).sub(hipR.getWorldPosition(new THREE.Vector3()))
    const Sp = S.addScaledVector(axis, -S.dot(axis))
    const Hp = H.addScaledVector(axis, -H.dot(axis))
    if (Sp.lengthSq() < 1e-8 || Hp.lengthSq() < 1e-8) return 0
    const cross = new THREE.Vector3().crossVectors(Hp, Sp)
    // 绕轴右手系的夹角里「左肩向前」是负角，取反成面板口径
    return -THREE.MathUtils.radToDeg(Math.atan2(axis.dot(cross), Hp.dot(Sp)))
  }

  /** 把躯干扭转角调到目标值：只转胸骨（脊柱与腰不动），绕当前躯干轴转差值 */
  setTorsoTwist(deg: number) {
    const chest = this.jointByName('torso_joint_3')
    if (!chest) return
    const delta = ((deg - this.getTorsoTwist() + 540) % 360) - 180
    if (Math.abs(delta) < 0.05) return
    const axis = this.torsoAxisWorld(new THREE.Vector3())
    // getTorsoTwist 对右手系角取了反，绕轴转 −delta 才是「正数 = 肩向右转」
    this.rotateJointWorld(chest, new THREE.Quaternion().setFromAxisAngle(axis, -THREE.MathUtils.degToRad(delta)))
  }

  // ── 照片生成姿势（v2.8.0，PRD 4.18 规则 12） ──────────────────

  /** 把关节 J 的骨骼方向（J → 其受控子关节 / 链尾探出点）转到目标方向（世界系）。
   *  minimal 旋转只管「甩方向」、不带绕轴扭转，扭转由 twistJoint 另补 */
  private aimJoint(j: JointInfo, targetDir: THREE.Vector3) {
    if (targetDir.lengthSq() < 1e-10) return
    const pivot = j.bone.getWorldPosition(new THREE.Vector3())
    const end = this.trackedEndWorld(j.name, new THREE.Vector3())
    if (!end) return
    const u = end.sub(pivot)
    if (u.lengthSq() < 1e-10) return
    u.normalize()
    const v = targetDir.clone().normalize()
    if (u.dot(v) < -0.9995) {
      // 几乎反向时 setFromUnitVectors 没有唯一的旋转轴：任选一个与 u 垂直的轴转 180°
      const ortho = Math.abs(u.x) < 0.9 ? new THREE.Vector3(1, 0, 0) : new THREE.Vector3(0, 1, 0)
      const axis = new THREE.Vector3().crossVectors(u, ortho).normalize()
      this.rotateJointWorld(j, new THREE.Quaternion().setFromAxisAngle(axis, Math.PI))
      return
    }
    this.rotateJointWorld(j, new THREE.Quaternion().setFromUnitVectors(u, v))
  }

  /** 绕关节自身的骨骼轴（世界系 axisWorld）扭转，让横向参考向量从 refCur 转到 refTgt（都先投影到垂直轴的平面） */
  private twistJoint(j: JointInfo, axisWorld: THREE.Vector3, refCur: THREE.Vector3, refTgt: THREE.Vector3) {
    const a = axisWorld.clone().normalize()
    const c = refCur.clone().addScaledVector(a, -refCur.dot(a))
    const t = refTgt.clone().addScaledVector(a, -refTgt.dot(a))
    if (c.lengthSq() < 1e-8 || t.lengthSq() < 1e-8) return
    const angle = Math.atan2(a.dot(new THREE.Vector3().crossVectors(c, t)), c.dot(t))
    if (Math.abs(angle) < 1e-4) return
    this.rotateJointWorld(j, new THREE.Quaternion().setFromAxisAngle(a, angle))
  }

  /** 用照片识别出的三维关键点摆姿势：按腰→脊柱→胸→颈→四肢的层级顺序，让每段骨骼在世界系里指向
   *  对应关键点的方向（绝对方向，与套用前的姿势无关）。方向对齐不带扭转，所以腰再按髋线补一次、
   *  胸按肩线补一次，肩相对髋的扭转才对。任一端可见度不足的骨骼段保持套用前的世界方向（不跟着躯干歪）、记入 skipped。
   *  调用方须先把人物整体朝向（root）摆好——之后各段都是世界系绝对对齐，画面上的结果就是照片方向 */
  applyPhotoPose(lm: PoseLandmark[], opts: PhotoFitOptions = {}): PhotoFitResult {
    const minVis = opts.minVis ?? 0.5
    const sw = (l: number, r: number): [number, number] => (opts.mirror ? [r, l] : [l, r])
    const [lSh, rSh] = sw(MP.lSh, MP.rSh)
    const [lEl, rEl] = sw(MP.lEl, MP.rEl)
    const [lWr, rWr] = sw(MP.lWr, MP.rWr)
    const [lHand, rHand] = sw(MP.lIndex, MP.rIndex)
    const [lPinky, rPinky] = sw(MP.lPinky, MP.rPinky)
    const [lHip, rHip] = sw(MP.lHip, MP.rHip)
    const [lKnee, rKnee] = sw(MP.lKnee, MP.rKnee)
    const [lAnkle, rAnkle] = sw(MP.lAnkle, MP.rAnkle)
    const [lFoot, rFoot] = sw(MP.lFoot, MP.rFoot)
    const [lEar, rEar] = sw(MP.lEar, MP.rEar)
    const vis = (i: number) => lm[i]?.visibility ?? 0
    const ok = (...idx: number[]) => idx.every((i) => vis(i) >= minVis)
    const P = (i: number) => toRig(lm[i])
    const mid = (a: number, b: number) => P(a).add(P(b)).multiplyScalar(0.5)
    const skipped = new Set<string>()
    const skip = (name: string) => skipped.add(name)
    const J = (name: string) => this.jointByName(name)!
    const pos = (name: string) => J(name).bone.getWorldPosition(new THREE.Vector3())
    const TORSO = ['torso_joint_1', 'torso_joint_2', 'torso_joint_3']
    // 没认准的四肢段保持「套用前的世界方向」而不是跟着骨盆 / 胸一起歪（躯干前俯时，没认准的支撑腿才不会斜着戳出去）：
    // 趁躯干还没动，先把四肢每段的方向记下来
    const segDir = (name: string) => {
      const end = this.trackedEndWorld(name, new THREE.Vector3())
      const dir = end?.sub(J(name).bone.getWorldPosition(new THREE.Vector3()))
      return dir && dir.lengthSq() > 1e-10 ? dir.normalize() : null
    }
    const kept = new Map<string, THREE.Vector3 | null>()
    for (const limb of ['arm', 'leg']) {
      for (const side of ['L', 'R']) {
        for (const seg of [1, 2, 3]) {
          const name = `${limb}_joint_${side}_${seg}`
          kept.set(name, segDir(name))
        }
      }
    }
    const keep = (name: string) => {
      const d = kept.get(name)
      if (d) this.aimJoint(J(name), d)
      skip(name)
    }

    // 躯干：腰 / 脊柱 / 胸 都指向「髋中 → 肩中」的躯干轴（直背即可，不还原驼背弧度）
    if (ok(lSh, rSh, lHip, rHip)) {
      const axis = mid(lSh, rSh).sub(mid(lHip, rHip))
      for (const name of TORSO) this.aimJoint(J(name), axis)
    } else {
      for (const name of TORSO) skip(name)
    }
    // 骨盆按髋线扭转（腰骨是四肢根骨的父级，转它腿跟着走，稍后各段再绝对对齐）
    if (ok(lHip, rHip)) {
      this.twistJoint(J('torso_joint_1'), pos('torso_joint_2').sub(pos('torso_joint_1')), pos('leg_joint_L_1').sub(pos('leg_joint_R_1')), P(lHip).sub(P(rHip)))
    }
    // 胸按肩线扭转 = 肩相对髋的扭转
    if (ok(lSh, rSh)) {
      this.twistJoint(J('torso_joint_3'), pos('neck_joint_1').sub(pos('torso_joint_3')), pos('arm_joint_L_1').sub(pos('arm_joint_R_1')), P(lSh).sub(P(rSh)))
    }
    // 颈指向「肩中 → 耳中」，头再按鼻尖方向转脸（两耳 / 鼻尖看不见就保持与胸的自然关系，不算 skipped）
    if (ok(lSh, rSh, lEar, rEar)) {
      this.aimJoint(J('neck_joint_1'), mid(lEar, rEar).sub(mid(lSh, rSh)))
      if (ok(MP.nose)) {
        const head = J('neck_joint_2')
        const headTip = this.trackedEndWorld('neck_joint_2', new THREE.Vector3())
        if (headTip) {
          const faceCur = this.headFaceLocal.clone().applyQuaternion(head.bone.getWorldQuaternion(new THREE.Quaternion()))
          this.twistJoint(head, headTip.sub(head.bone.getWorldPosition(new THREE.Vector3())), faceCur, P(MP.nose).sub(mid(lEar, rEar)))
        }
      }
    }

    const arm = (side: 'L' | 'R', s: number, e: number, w: number, hand: number, pinky: number) => {
      if (ok(s, e)) this.aimJoint(J(`arm_joint_${side}_1`), P(e).sub(P(s)))
      else keep(`arm_joint_${side}_1`)
      if (ok(e, w)) this.aimJoint(J(`arm_joint_${side}_2`), P(w).sub(P(e)))
      else keep(`arm_joint_${side}_2`)
      if (!ok(w)) keep(`arm_joint_${side}_3`)
      else if (ok(hand, pinky)) this.aimJoint(J(`arm_joint_${side}_3`), P(hand).add(P(pinky)).multiplyScalar(0.5).sub(P(w)))
    }
    arm('L', lSh, lEl, lWr, lHand, lPinky)
    arm('R', rSh, rEl, rWr, rHand, rPinky)

    const leg = (side: 'L' | 'R', h: number, k: number, a: number, f: number) => {
      if (ok(h, k)) this.aimJoint(J(`leg_joint_${side}_1`), P(k).sub(P(h)))
      else keep(`leg_joint_${side}_1`)
      if (ok(k, a)) this.aimJoint(J(`leg_joint_${side}_2`), P(a).sub(P(k)))
      else keep(`leg_joint_${side}_2`)
      if (!ok(a)) keep(`leg_joint_${side}_3`)
      else if (ok(f)) this.aimJoint(J(`leg_joint_${side}_3`), P(f).sub(P(a)))
    }
    leg('L', lHip, lKnee, lAnkle, lFoot)
    leg('R', rHip, rKnee, rAnkle, rFoot)

    const keys = [lSh, rSh, lEl, rEl, lWr, rWr, lHip, rHip, lKnee, rKnee, lAnkle, rAnkle]
    const meanVis = keys.reduce((s, i) => s + Math.min(1, vis(i)), 0) / keys.length
    return { skipped: [...skipped], meanVis }
  }

  /** 照片套用时没认准的关节标黄（与把手同色）：下一次改姿势自动清除 */
  setJointWarnings(names: string[]) {
    const set = new Set(names)
    this.joints.forEach((j, i) => {
      this.spheres[i].material = set.has(j.name) ? this.handleMat : this.jointMat
    })
    this.warned = set.size > 0
  }

  private clearJointWarnings() {
    if (!this.warned) return
    this.setJointWarnings([])
  }

  /** 显示模式：人模（体块网格）/ 火柴人（骨骼杆 + 躯干盒 + 头型球） */
  setStickMode(on: boolean) {
    this.stickMode = on
    this.applyVisibility()
  }

  /** 躯干立体盒开关（只在火柴人模式生效） */
  setTorsoBox(on: boolean) {
    this.torsoBoxOn = on
    this.applyVisibility()
  }

  /** 俯视档把头型球缩一截：从头顶看它会盖住肩线与躯干盒上圈（鼻锥照常指正面） */
  setHeadShrunk(on: boolean) {
    this.headBall.scale.setScalar(on ? 0.6 : 1)
  }

  private applyVisibility() {
    for (const m of this.bodyMeshes) m.visible = !this.stickMode
    const boxShown = this.stickMode && this.torsoBoxOn
    this.stickBones.forEach((b, i) => (b.visible = this.stickMode && !(boxShown && this.torsoStick[i])))
    this.headBall.visible = this.stickMode
    this.torsoBox.visible = boxShown
    this.torsoBoxEdges.visible = boxShown
    // 把手是编辑辅助物，随「显示关节点」一起开关，截图时能拿到干净画面
    for (const h of this.handles) h.visible = boxShown && this.showJoints
  }

  setOverlayVisible(lines: boolean, joints: boolean) {
    this.showJoints = joints
    this.lines.visible = lines
    for (const s of this.spheres) s.visible = joints
    this.applyVisibility()
  }

  setAccent(color: THREE.Color) {
    this.lineMat.color.copy(color)
    this.jointMat.color.copy(color)
    // 正面亮一档：同色提亮，正反面在半透明盒面上一眼可辨
    this.boxSideMat.color.copy(color)
    this.boxFrontMat.color.copy(color).lerp(WHITE, 0.55)
  }

  setJointScale(s: number) {
    for (const m of this.spheres) m.scale.setScalar(s)
    for (const h of this.handles) h.scale.setScalar(s * 0.75)
  }

  /** 选中态：本具高亮为强调色，未选中压暗灰；身体加一点自发光便于区分 */
  setSelection(selected: boolean, accent: THREE.Color, dim: THREE.Color) {
    this.setAccent(selected ? accent : dim)
    for (const m of this.bodyMats) m.emissive.setScalar(selected ? 0.18 : 0)
  }

  dispose(scene: THREE.Scene) {
    scene.remove(this.root, this.lines, this.torsoBox, this.torsoBoxEdges)
    for (const s of this.spheres) scene.remove(s)
    for (const b of this.stickBones) scene.remove(b)
    for (const h of this.handles) scene.remove(h)
    this.lines.geometry.dispose()
    this.torsoBox.geometry.dispose()
    this.torsoBoxEdges.geometry.dispose()
    this.headBall.geometry.dispose()
    if (this.nose) this.nose.geometry.dispose()
    this.lineMat.dispose()
    this.jointMat.dispose()
    this.stickMat.dispose()
    this.boxSideMat.dispose()
    this.boxFrontMat.dispose()
    this.handleMat.dispose()
    for (const m of this.bodyMats) m.dispose()
  }
}
