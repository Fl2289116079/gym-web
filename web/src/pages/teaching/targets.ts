/** 教学演示（FR-20，v2.5.0）：攻击目标点、攻击端与轨迹线（《火柴人计划》阶段四）。
 *  目标点小球挂骨骼上随姿势移动；攻击端 = 腕/踝关节世界坐标；
 *  轨迹线为预分配顶点的 polyline，采样时按最小间距去重。
 *  攻击目标（勾选的点位）与实际接触（进入阈值半径的即时判定）分别呈现 */
import * as THREE from 'three'
import type { FigureRig } from './rig'

export interface TargetDef {
  key: string
  label: string
  bone: string
  /** 骨骼局部偏移：把点探到体表附近 */
  offset: [number, number, number]
}

/** 可勾选的攻击目标位（头部/躯干/侧肋/手臂/腿） */
export const TARGET_DEFS: TargetDef[] = [
  { key: 'head', label: '头部', bone: 'neck_joint_2', offset: [0, 0.06, 0.07] },
  { key: 'chest', label: '胸部', bone: 'torso_joint_3', offset: [0, 0, 0.07] },
  { key: 'belly', label: '腹部', bone: 'torso_joint_1', offset: [0, 0.03, 0.07] },
  { key: 'flankL', label: '左肋', bone: 'torso_joint_2', offset: [-0.1, 0, 0.06] },
  { key: 'flankR', label: '右肋', bone: 'torso_joint_2', offset: [0.1, 0, 0.06] },
  { key: 'armL', label: '左臂', bone: 'arm_joint_L_2', offset: [-0.06, 0.02, 0] },
  { key: 'armR', label: '右臂', bone: 'arm_joint_R_2', offset: [0.06, 0.02, 0] },
  { key: 'legL', label: '左腿', bone: 'leg_joint_L_2', offset: [-0.05, 0, 0.04] },
  { key: 'legR', label: '右腿', bone: 'leg_joint_R_2', offset: [0.05, 0, 0.04] },
]

/** 可作为攻击端的肢体末端（腕/踝） */
export const ATTACK_LIMBS = [
  { key: 'leg_joint_R_3', label: '右脚' },
  { key: 'leg_joint_L_3', label: '左脚' },
  { key: 'arm_joint_R_3', label: '右手' },
  { key: 'arm_joint_L_3', label: '左手' },
]

/** 接触判定半径（米）：攻击端到目标点距离小于该值视为触及 */
export const CONTACT_RADIUS = 0.18

const MARKER_IDLE = new THREE.Color('#f43f5e')
const MARKER_HIT = new THREE.Color('#22c55e')

let sharedMarkerGeo: THREE.SphereGeometry | null = null
function markerGeo() {
  if (!sharedMarkerGeo) sharedMarkerGeo = new THREE.SphereGeometry(0.042, 14, 10)
  return sharedMarkerGeo
}

/** 一具人模的攻击目标标记组：挂骨骼、可勾选显隐、触及变色 */
export class TargetMarkers {
  private readonly items = new Map<string, { def: TargetDef; mesh: THREE.Mesh; mat: THREE.MeshBasicMaterial }>()

  constructor(fig: FigureRig) {
    for (const def of TARGET_DEFS) {
      const bone = fig.root.getObjectByName(def.bone)
      if (!bone) continue
      const mat = new THREE.MeshBasicMaterial({ color: MARKER_IDLE, depthTest: false, transparent: true, opacity: 0.92 })
      const mesh = new THREE.Mesh(markerGeo(), mat)
      mesh.renderOrder = 12
      mesh.frustumCulled = false
      mesh.visible = false
      mesh.position.set(...def.offset)
      bone.add(mesh)
      this.items.set(def.key, { def, mesh, mat })
    }
  }

  setVisible(enabledKeys: Set<string>) {
    this.items.forEach(({ mesh }, key) => {
      mesh.visible = enabledKeys.has(key)
    })
  }

  /** 即时接触态：进入阈值的目标点变绿 */
  setHit(key: string, on: boolean) {
    const it = this.items.get(key)
    if (it) it.mat.color.copy(on ? MARKER_HIT : MARKER_IDLE)
  }

  resetHits() {
    this.items.forEach(({ mat }) => mat.color.copy(MARKER_IDLE))
  }

  worldPos(key: string, out: THREE.Vector3): THREE.Vector3 | null {
    const it = this.items.get(key)
    if (!it || !it.mesh.visible) return null
    return it.mesh.getWorldPosition(out)
  }

  dispose() {
    this.items.forEach(({ mesh }) => mesh.parent?.remove(mesh))
    this.items.forEach(({ mat }) => mat.dispose())
    this.items.clear()
  }
}

/** 攻击端轨迹线：一条预分配 polyline，够画 5 分钟 @30fps 采样 */
export class AttackTrail {
  readonly line: THREE.Line
  private readonly attr: THREE.BufferAttribute
  private count = 0
  private readonly last = new THREE.Vector3()
  private started = false

  constructor(scene: THREE.Scene) {
    const MAX = 9000
    const geo = new THREE.BufferGeometry()
    this.attr = new THREE.BufferAttribute(new Float32Array(MAX * 3), 3)
    geo.setAttribute('position', this.attr)
    geo.setDrawRange(0, 0)
    this.line = new THREE.Line(geo, new THREE.LineBasicMaterial({ color: '#fb923c', depthTest: false, transparent: true, opacity: 0.9 }))
    this.line.renderOrder = 9
    this.line.frustumCulled = false
    scene.add(this.line)
  }

  /** 采样：与上一点间距小于 4cm 的跳过（静止/慢速时不堆积重复点） */
  push(p: THREE.Vector3) {
    if (this.started && p.distanceTo(this.last) < 0.04) return
    this.attr.setXYZ(this.count, p.x, p.y, p.z)
    this.count++
    this.last.copy(p)
    this.started = true
    this.attr.needsUpdate = true
    this.line.geometry.setDrawRange(0, this.count)
  }

  clear() {
    this.count = 0
    this.started = false
    this.line.geometry.setDrawRange(0, 0)
  }

  dispose(scene: THREE.Scene) {
    scene.remove(this.line)
    this.line.geometry.dispose()
    ;(this.line.material as THREE.Material).dispose()
  }
}
