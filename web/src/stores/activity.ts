/**
 * 篝火晚会活动可见性（v2.3.1）：管理端菜单「活动」与学员端入口的显示依据。
 * 与阈值同款刷新节奏——切页/窗口聚焦时重拉，超管改了配置全体在线账号即时生效。
 * loaded 供活动页区分「还没拉到配置」与「确认无权看」：前者停留，后者跳回首页。
 */
import { create } from 'zustand'
import { activityApi } from '@/api/activity'

interface ActivityState {
  visible: boolean
  title: string
  loaded: boolean
  load: () => Promise<void>
}

export const useActivityStore = create<ActivityState>()((set) => ({
  visible: false,
  title: '篝火晚会',
  loaded: false,
  load: async () => {
    try {
      const v = await activityApi.bonfireVisible()
      // 异常体（如会话刚过期）保持当前值，避免把菜单误闪成隐藏
      if (typeof v?.visible === 'boolean') {
        set({ visible: v.visible, title: v.title || '篝火晚会', loaded: true })
      }
    } catch {
      /* 提示由请求拦截器统一处理 */
    }
  },
}))
