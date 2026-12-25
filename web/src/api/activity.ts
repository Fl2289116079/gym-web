/** 篝火晚会活动（v2.3.1，限时的活动展示）：可见性 + 超管配置（PRD 4.17） */
import { get, put } from './request'
import type { Role } from '@/types'

/** 活动配置表单（超管读/写） */
export interface ActivityConfig {
  enabled: boolean
  title: string
  roles: Role[]
}

/** 当前用户对活动是否可见（不可见时 title 为 null） */
export interface ActivityVisible {
  visible: boolean
  title: string | null
}

export const activityApi = {
  /** 菜单/入口的显示依据：任何登录角色可读 */
  bonfireVisible: () => get<ActivityVisible>('/activity/bonfire'),
  bonfireConfig: () => get<ActivityConfig>('/activity/bonfire/config'),
  bonfireConfigUpdate: (data: ActivityConfig) => put<null>('/activity/bonfire/config', data),
}
