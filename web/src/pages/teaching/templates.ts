/** 教学演示（FR-20，v2.5.0）：动作模板与场景项目的本地存储（《火柴人计划》阶段五轻量项）。
 *  数据只存浏览器 localStorage 与用户导出的本地 JSON 文件，不上传服务器（PRD 4.18 规则 1）。
 *  模板分两类：pose = 单帧姿势（套用到选中人物）；scene = 完整场景（人物数/站位/轨道/标注/攻击设置整体还原） */
import * as THREE from 'three'
import type { Pose } from './rig'


const LS_KEY = 'teaching_projects_v1'

/** 四元数序列化（JSON 友好），rest 口径与运行时 Pose 一致 */
export type SerializedPose = Record<string, [number, number, number, number]>

export interface ProjectFig {
  posX: number
  posZ: number
  facingDeg: number
  delayMs: number
  segMs: number
  frames: SerializedPose[]
}

export interface TeachingProject {
  version: 1
  kind: 'pose' | 'scene'
  figCount: number
  figs: (ProjectFig | null)[]
  annotations: { text: string; pos: [number, number, number] }[]
  attack: {
    limb: string
    targetFig: number | null
    targets: string[]
    showTrail: boolean
  } | null
}

export interface StoredProject {
  id: string
  name: string
  kind: 'pose' | 'scene'
  createdAt: number
  data: TeachingProject
}

export function serializePose(p: Pose): SerializedPose {
  const out: SerializedPose = {}
  for (const [k, q] of Object.entries(p)) out[k] = [q.x, q.y, q.z, q.w]
  return out
}

export function deserializePose(s: SerializedPose): Pose {
  const out: Pose = {}
  for (const [k, v] of Object.entries(s)) out[k] = new THREE.Quaternion(v[0], v[1], v[2], v[3])
  return out
}

export function listProjects(): StoredProject[] {
  try {
    const raw = localStorage.getItem(LS_KEY)
    if (!raw) return []
    const arr = JSON.parse(raw) as StoredProject[]
    return Array.isArray(arr) ? arr : []
  } catch {
    return []
  }
}

function persistAll(items: StoredProject[]) {
  localStorage.setItem(LS_KEY, JSON.stringify(items))
}

export function saveProject(name: string, data: TeachingProject): StoredProject[] {
  const items = listProjects()
  const item: StoredProject = {
    id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
    name,
    kind: data.kind,
    createdAt: Date.now(),
    data,
  }
  items.unshift(item)
  persistAll(items)
  return items
}

export function deleteProject(id: string): StoredProject[] {
  const items = listProjects().filter((x) => x.id !== id)
  persistAll(items)
  return items
}

/** 导出 JSON 文件（保存项目到本地，可再次导入继续编辑） */
export function exportJson(data: TeachingProject, name: string) {
  const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `${name || '教学演示'}.json`
  a.click()
  URL.revokeObjectURL(a.href)
}

/** 读取用户选择的 JSON 文件 */
export function importJsonFile(file: File): Promise<TeachingProject> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => {
      try {
        const data = JSON.parse(String(reader.result)) as TeachingProject
        if (data?.version !== 1 || !Array.isArray(data.figs)) throw new Error('格式不符')
        resolve(data)
      } catch (e) {
        reject(e instanceof Error ? e : new Error('文件解析失败'))
      }
    }
    reader.onerror = () => reject(new Error('文件读取失败'))
    reader.readAsText(file)
  })
}
