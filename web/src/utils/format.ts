/** 格式化工具 */
import dayjs from 'dayjs'

export const fmtDate = (d?: string | null): string => (d ? dayjs(d).format('YYYY-MM-DD') : '-')

export const fmtDateTime = (d?: string | null): string => (d ? dayjs(d).format('YYYY-MM-DD HH:mm:ss') : '-')

export const fmtMoney = (n?: number | null): string =>
  `¥${(n ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`

export const fmtDelta = (delta: number): string => (delta > 0 ? `+${delta}` : `${delta}`)
