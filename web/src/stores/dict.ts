/** 字典缓存（学习项目/课时类型，PRD 4.12 配置管理） */
import { create } from 'zustand'
import type { DictItem } from '@/types'
import { systemApi } from '@/api/system'

interface DictState {
  projects: DictItem[]
  lessonTypes: DictItem[]
  loaded: boolean
  load: () => Promise<void>
}

export const useDictStore = create<DictState>()((set) => ({
  projects: [],
  lessonTypes: [],
  loaded: false,
  load: async () => {
    const [projects, lessonTypes] = await Promise.all([
      systemApi.dictList('PROJECT'),
      systemApi.dictList('LESSON_TYPE'),
    ])
    set({ projects, lessonTypes, loaded: true })
  },
}))

/** 项目下拉选项（含「全部」由调用方自行拼接） */
export const projectOptions = (dict: DictState): string[] => dict.projects.map((p) => p.label)
export const lessonTypeOptions = (dict: DictState): string[] => dict.lessonTypes.map((t) => t.label)
