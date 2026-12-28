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

/** 标准身高（米）：所有实例归一化到同一高度，脚底落在 y=0 */
const FIGURE_HEIGHT = 1.7

/** 链尾关节「末端跟随」探出长度（米）：腕→手尖、头→头顶、脚尖→趾尖 */
const LEAF_END_OFFSET = 0.08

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
  /** 手尖活动点（v2.6.1）：腕关节没有受控子关节（拖腕球=转肘），加一个小圆点
   *  在手尖位置，拖它=转腕关节让手跟手——脚有「脚尖」点、手对应补这个 */
  readonly handTips: { mesh: THREE.Mesh; wristName: string }[] = []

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
    // 手尖活动点（v2.6.1）：比关节球略小，位置=trackedEndWorld(腕) 的同一探出点，
    // 拖它=转腕（engine 拾取后走 rotateSelf 分支）
    for (const side of ['L', 'R'] as const) {
      const wristName = `arm_joint_${side}_3`
      if (!this.joints.some((j) => j.name === wristName)) continue
      const m = new THREE.Mesh(sphereGeo(), this.jointMat)
      m.renderOrder = 11
      m.frustumCulled = false
      m.scale.setScalar(0.75)
      this.handTips.push({ mesh: m, wristName })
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
      this.nose.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), faceLocal)
      // 头骨局部 +Y 沿颈到头顶延伸，原点上抬到头中部、沿面朝方向探出头盒
      this.nose.position.copy(faceLocal).multiplyScalar(0.12).add(new THREE.Vector3(0, 0.05, 0))
      this.nose.castShadow = true
      head.add(this.nose)
    }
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
    // 手尖点 = trackedEndWorld(腕) 同一探出点，保证「抓的就是跟随点」
    for (const h of this.handTips) {
      const b = this.jointByName(h.wristName)!.bone
      b.updateWorldMatrix(true, false)
      h.mesh.position.copy(b.localToWorld(new THREE.Vector3(0, LEAF_END_OFFSET, 0)))
    }
    if (this.stickBones[0].visible) {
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
  }

  /** 显示模式：人模（体块网格）/ 火柴人（只留加粗骨骼杆，体块隐藏） */
  setStickMode(on: boolean) {
    for (const m of this.bodyMeshes) m.visible = !on
    for (const b of this.stickBones) b.visible = on
  }

  setOverlayVisible(lines: boolean, joints: boolean) {
    this.lines.visible = lines
    for (const s of this.spheres) s.visible = joints
    for (const h of this.handTips) h.mesh.visible = joints
  }

  setAccent(color: THREE.Color) {
    this.lineMat.color.copy(color)
    this.jointMat.color.copy(color)
  }

  setJointScale(s: number) {
    for (const m of this.spheres) m.scale.setScalar(s)
    for (const h of this.handTips) h.mesh.scale.setScalar(s * 0.75)
  }

  /** 选中态：本具高亮为强调色，未选中压暗灰；身体加一点自发光便于区分 */
  setSelection(selected: boolean, accent: THREE.Color, dim: THREE.Color) {
    this.setAccent(selected ? accent : dim)
    for (const m of this.bodyMats) m.emissive.setScalar(selected ? 0.18 : 0)
  }

  dispose(scene: THREE.Scene) {
    scene.remove(this.root, this.lines)
    for (const s of this.spheres) scene.remove(s)
    for (const h of this.handTips) scene.remove(h.mesh)
    for (const b of this.stickBones) scene.remove(b)
    this.lines.geometry.dispose()
    if (this.nose) this.nose.geometry.dispose()
    this.lineMat.dispose()
    this.jointMat.dispose()
    this.stickMat.dispose()
    for (const m of this.bodyMats) m.dispose()
  }
}
