/**
 * 预警阈值（PRD 4.12 配置管理）：页面上的预警计算一律用服务端当前阈值。
 * 此前前端写死 3 / 7（读的是一个从未被写入的全局变量），所以超管改了阈值后其它账号看不到变化；
 * 现在每个角色进入系统、切换页面、窗口重新获得焦点时都会重新拉取，阈值改动即时同步到全部子账号。
 */
import { create } from 'zustand'
import { systemApi } from '@/api/system'

export const DEFAULT_THRESHOLD = { lowLessonThreshold: 3, nearExpireDays: 7 }

interface ConfigState {
  threshold: { lowLessonThreshold: number; nearExpireDays: number }
  load: () => Promise<void>
}

export const useConfigStore = create<ConfigState>()((set) => ({
  threshold: DEFAULT_THRESHOLD,
  load: async () => {
    try {
      const c = await systemApi.configGet()
      // 字段缺失或不是数字（如会话过期返回异常体）时保持当前值，避免把阈值污染成 NaN
      if (typeof c?.lowLessonThreshold === 'number' && typeof c?.nearExpireDays === 'number') {
        set({ threshold: { lowLessonThreshold: c.lowLessonThreshold, nearExpireDays: c.nearExpireDays } })
      }
    } catch {
      /* 提示由请求拦截器统一处理 */
    }
  },
}))
