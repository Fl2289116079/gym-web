/** 预警计算 —— 与 PRD 4.3 规则及服务端保持一致（阈值取服务端配置，默认 3 / 7 天） */
import dayjs from 'dayjs'
import { useConfigStore } from '@/stores/config'

export interface AlertFlags {
  lowLesson: boolean
  nearExpire: boolean
  expired: boolean
}

export type Threshold = { lowLessonThreshold: number; nearExpireDays: number }

/**
 * 三档预警。不限次卡（v1.2.0）没有课时余额：不触发「课时少」，也不会被当成「无课时」；
 * 临到期与已到期照常按到期时间计算。到期时间为空（v1.6.0 导入的历史学员）不算临到期/已到期。
 */
export function getAlerts(
  lessonCount: number,
  expireDate?: string | null,
  threshold?: Threshold,
  unlimited = false,
): AlertFlags {
  const low = threshold?.lowLessonThreshold ?? 3
  const near = threshold?.nearExpireDays ?? 7
  const days = expireDate ? dayjs(expireDate).startOf('day').diff(dayjs().startOf('day'), 'day') : null
  return {
    lowLesson: !unlimited && lessonCount <= low,
    nearExpire: days !== null && days >= 0 && days <= near,
    expired: days !== null && days < 0,
  }
}

/** 当前生效阈值（服务端配置）。在组件里调用：阈值刷新时组件会跟着重新渲染 */
export function useThreshold(): Threshold {
  return useConfigStore((s) => s.threshold)
}

/** 课时处的展示文案：不限次学员没有课时数字 */
export const lessonLabel = (student: { lessonCount: number; unlimited: boolean }): string =>
  student.unlimited ? '不限次' : `${student.lessonCount}`

/** 预警标签文案（PRD 4.7.1 选中清单） */
export function alertTags(flags: AlertFlags, lessonCount: number, unlimited = false): string[] {
  const tags: string[] = []
  if (!unlimited) {
    if (lessonCount <= 0) tags.push('[无课时]')
    else if (flags.lowLesson) tags.push('[课时少]')
  }
  if (flags.nearExpire) tags.push('[临到期]')
  if (flags.expired) tags.push('[已到期]')
  return tags
}

/** 行/卡片着色规则：对齐单机版视觉（PRD 4.3 规则 5 + config.py 颜色）。
 *  深色模式（v2.1.0 补齐）：同色相半透明底 + 提亮字色，硬编码浅色值在暗底上会发灰刺眼 */
export function alertRowStyle(
  flags: AlertFlags,
  lessonCount: number,
  unlimited = false,
  dark = false,
): React.CSSProperties {
  if (!unlimited && lessonCount <= 0) return { color: '#86868B' }
  if (flags.expired) return dark ? { background: 'rgba(255, 49, 65, 0.18)', color: '#FF6B6D' } : { background: '#FFE5E5', color: '#FF3B30' }
  if (flags.lowLesson) return dark ? { background: 'rgba(255, 143, 31, 0.16)' } : { background: '#FFF4E5' }
  if (flags.nearExpire) return dark ? { background: 'rgba(255, 49, 65, 0.16)' } : { background: '#FFE5E5' }
  return {}
}
