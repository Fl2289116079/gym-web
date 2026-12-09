/** 格式化工具 */
import dayjs from 'dayjs'

export const fmtDate = (d?: string | null): string => (d ? dayjs(d).format('YYYY-MM-DD') : '-')

export const fmtDateTime = (d?: string | null): string => (d ? dayjs(d).format('YYYY-MM-DD HH:mm:ss') : '-')

export const fmtMoney = (n?: number | null): string =>
  `¥${(n ?? 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`

export const fmtDelta = (delta: number): string => (delta > 0 ? `+${delta}` : `${delta}`)

/**
 * 地址栏里的 ID 参数。接口返回的 ID 实际是数字串（Long 统一序列化成字符串），下拉选项、列表行用的都是它；
 * 从地址栏读出来的 ID 必须保持同样的字符串形态，否则和选项对不上（下拉框显示成裸数字、名称查不到）。
 * 类型仍按项目惯例标成 number。
 */
export const idParam = (v: string | null): number | undefined =>
  v && /^\d+$/.test(v) ? (v as unknown as number) : undefined
