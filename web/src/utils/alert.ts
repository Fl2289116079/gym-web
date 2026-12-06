/** 预警计算 —— 与 PRD 4.3 规则及服务端保持一致（阈值从配置读，默认 3 / 7 天） */
import dayjs from 'dayjs'
import { useDictStore } from '@/stores/dict'

export interface AlertFlags {
  lowLesson: boolean
  nearExpire: boolean
  expired: boolean
}

export function getAlerts(
  lessonCount: number,
  expireDate: string,
  threshold: { lowLessonThreshold: number; nearExpireDays: number },
): AlertFlags {
  const days = dayjs(expireDate).startOf('day').diff(dayjs().startOf('day'), 'day')
  return {
    lowLesson: lessonCount <= threshold.lowLessonThreshold,
    nearExpire: days >= 0 && days <= threshold.nearExpireDays,
    expired: days < 0,
  }
}

/** 当前生效阈值（未加载配置时用单机版默认值 3 / 7，见 PRD 4.3） */
export function currentThreshold(): { lowLessonThreshold: number; nearExpireDays: number } {
  const conf = (window as unknown as { gymThreshold?: { lowLessonThreshold: number; nearExpireDays: number } }).gymThreshold
  return conf ?? { lowLessonThreshold: 3, nearExpireDays: 7 }
}

export function thresholdSetter() {
  return useDictStore.getState
}

/** 预警标签文案（PRD 4.7.1 选中清单） */
export function alertTags(flags: AlertFlags, lessonCount: number): string[] {
  const tags: string[] = []
  if (lessonCount <= 0) tags.push('[无课时]')
  else if (flags.lowLesson) tags.push('[课时少]')
  if (flags.nearExpire) tags.push('[临到期]')
  if (flags.expired) tags.push('[已到期]')
  return tags
}

/** 行着色规则：对齐单机版视觉（PRD 4.3 规则 5 + config.py 颜色） */
export function alertRowStyle(flags: AlertFlags, lessonCount: number): React.CSSProperties {
  if (lessonCount <= 0) return { color: '#86868B' }
  if (flags.expired) return { background: '#FFE5E5', color: '#FF3B30' }
  if (flags.lowLesson) return { background: '#FFF4E5' }
  if (flags.nearExpire) return { background: '#FFE5E5' }
  return {}
}
