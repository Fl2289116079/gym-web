/** 教学演示（FR-20，v2.5.0）：场景内文字标注与大关节角度显示（《火柴人计划》阶段四）。
 *  用 CanvasTexture 文字 Sprite 而非 CSS2D——截图 toDataURL 与 MediaRecorder 录制的都是画布，
 *  DOM 覆盖层画不进去，Sprite 才能随截图/录像一起导出 */
import * as THREE from 'three'
import type { FigureRig } from './rig'

const CANVAS_H = 96
const FONT = '44px "PingFang SC", "Microsoft YaHei", system-ui, sans-serif'

let sharedLabelMat: THREE.SpriteMaterial | null = null

function drawText(text: string, accent?: string): { canvas: HTMLCanvasElement; w: number; h: number } {
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')!
  ctx.font = FONT
  const tw = Math.ceil(ctx.measureText(text).width)
  const pad = 22
  canvas.width = tw + pad * 2
  canvas.height = CANVAS_H
  const c2 = canvas.getContext('2d')!
  // 圆角深色底 + 白字，深浅场景里都可读
  c2.font = FONT
  const r = 24
  c2.beginPath()
  c2.roundRect(0, 0, canvas.width, canvas.height, r)
  c2.fillStyle = 'rgba(15, 23, 42, 0.82)'
  c2.fill()
  c2.fillStyle = accent ?? '#ffffff'
  c2.textBaseline = 'middle'
  c2.fillText(text, pad, canvas.height / 2 + 2)
  return { canvas, w: canvas.width, h: canvas.height }
}

/** 世界高度的 1 单位 = 0.14m 的文字牌 */
function makeSprite(text: string, worldH: number, accent?: string): { sprite: THREE.Sprite; mat: THREE.SpriteMaterial; worldH: number } {
  const { canvas, w, h } = drawText(text, accent)
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  const mat = sharedLabelMat && !accent
    ? sharedLabelMat
    : new THREE.SpriteMaterial({ map: texture, depthTest: false, transparent: true })
  const sprite = new THREE.Sprite(mat)
  sprite.renderOrder = 20
  sprite.frustumCulled = false
  const worldW = (worldH * w) / h
  sprite.scale.set(worldW, worldH, 1)
  return { sprite, mat, worldH }
}

export interface Annotation {
  id: number
  text: string
  pos: [number, number, number]
  sprite: THREE.Sprite
}

/** 场景文字标注管理：增删、持久化时只存 text/pos（sprite 运行时重建） */
export class AnnotationLayer {
  private nextId = 1
  private readonly items = new Map<number, Annotation>()

  constructor(private readonly scene: THREE.Scene) {}

  add(text: string, pos: THREE.Vector3): Annotation {
    const { sprite } = makeSprite(text, 0.14)
    sprite.position.copy(pos)
    this.scene.add(sprite)
    const a: Annotation = { id: this.nextId++, text, pos: [pos.x, pos.y, pos.z], sprite }
    this.items.set(a.id, a)
    return a
  }

  remove(id: number) {
    const a = this.items.get(id)
    if (!a) return
    this.scene.remove(a.sprite)
    const mat = a.sprite.material as THREE.SpriteMaterial
    mat.map?.dispose()
    mat.dispose()
    this.items.delete(id)
  }

  list(): Annotation[] {
    return [...this.items.values()]
  }

  clear() {
    for (const a of this.list()) this.remove(a.id)
  }
}

/** 角度标注的 8 个大关节：parent → joint → child 三点算夹角（关节内侧角度） */
export const ANGLE_JOINTS = [
  { name: 'arm_joint_L_1', child: 'arm_joint_L_2', parent: 'torso_joint_3' },
  { name: 'arm_joint_R_1', child: 'arm_joint_R_2', parent: 'torso_joint_3' },
  { name: 'arm_joint_L_2', child: 'arm_joint_L_3', parent: 'arm_joint_L_1' },
  { name: 'arm_joint_R_2', child: 'arm_joint_R_3', parent: 'arm_joint_R_1' },
  { name: 'leg_joint_L_1', child: 'leg_joint_L_2', parent: 'torso_joint_1' },
  { name: 'leg_joint_R_1', child: 'leg_joint_R_2', parent: 'torso_joint_1' },
  { name: 'leg_joint_L_2', child: 'leg_joint_L_3', parent: 'leg_joint_L_1' },
  { name: 'leg_joint_R_2', child: 'leg_joint_R_3', parent: 'leg_joint_R_1' },
] as const

const _pa = new THREE.Vector3()
const _pc = new THREE.Vector3()
const _pj = new THREE.Vector3()
const _d1 = new THREE.Vector3()
const _d2 = new THREE.Vector3()

/** 一具人模的大关节角度标注：文字随角度变化重绘（变化 ≥1° 才重画，省纹理上传） */
export class AngleLabels {
  private readonly entries: { joint: string; child: string; parent: string; sprite: THREE.Sprite; mat: THREE.SpriteMaterial; worldH: number; last: number }[] = []
  private visible = false

  constructor(private readonly fig: FigureRig, scene: THREE.Scene) {
    for (const def of ANGLE_JOINTS) {
      const label = fig.jointByName(def.name)?.label ?? ''
      const { sprite, mat, worldH } = makeSprite(`${label} 180°`, 0.075, '#fbbf24')
      sprite.visible = false
      scene.add(sprite)
      this.entries.push({ joint: def.name, child: def.child, parent: def.parent, sprite, mat, worldH, last: -999 })
    }
  }

  setVisible(on: boolean) {
    this.visible = on
    this.entries.forEach((e) => {
      e.sprite.visible = on
    })
  }

  /** 每次渲染前调用：更新位置与文字（仅选中人物的标注组被更新） */
  update() {
    if (!this.visible) return
    for (const e of this.entries) {
      const j = this.fig.jointByName(e.joint)
      const c = this.fig.jointByName(e.child)
      const p = this.fig.jointByName(e.parent)
      if (!j || !c || !p) continue
      j.bone.getWorldPosition(_pj)
      p.bone.getWorldPosition(_pa)
      c.bone.getWorldPosition(_pc)
      _d1.subVectors(_pa, _pj).normalize()
      _d2.subVectors(_pc, _pj).normalize()
      const deg = Math.round(THREE.MathUtils.radToDeg(Math.acos(THREE.MathUtils.clamp(_d1.dot(_d2), -1, 1))))
      if (deg !== e.last) {
        e.last = deg
        const label = this.fig.jointByName(e.joint)?.label ?? ''
        redraw(e, `${label} ${deg}°`)
      }
      e.sprite.position.copy(_pj).add(new THREE.Vector3(0, 0.09, 0))
    }
  }

  dispose(scene: THREE.Scene) {
    for (const e of this.entries) {
      scene.remove(e.sprite)
      ;(e.mat.map as THREE.Texture | null)?.dispose()
      e.mat.dispose()
    }
    this.entries.length = 0
  }
}

/** 重画一张角度牌的纹理（尺寸按新文字宽度自适应） */
function redraw(e: { sprite: THREE.Sprite; mat: THREE.SpriteMaterial; worldH: number }, text: string) {
  const { canvas, w, h } = drawText(text, '#fbbf24')
  const old = e.mat.map as THREE.CanvasTexture | null
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  e.mat.map = texture
  e.mat.needsUpdate = true
  old?.dispose()
  e.sprite.scale.set((e.worldH * w) / h, e.worldH, 1)
}
