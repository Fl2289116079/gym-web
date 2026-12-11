/** 格式化工具 */
import dayjs, { Dayjs } from 'dayjs'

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

/**
 * 手输的上课时间「时:分」（v1.6.0，排课表单不再用 TimePicker 下拉：手机上滑不动）。
 * 兼容「9:05」「16：25」全角冒号；合法返回 dayjs，非法返回 undefined。
 */
export const parseHM = (v?: string | null): Dayjs | undefined => {
  if (!v) return undefined
  const m = v.trim().match(/^(\d{1,2})[:：](\d{1,2})$/)
  if (!m) return undefined
  const h = Number(m[1])
  const min = Number(m[2])
  return h < 24 && min < 60 ? dayjs().hour(h).minute(min) : undefined
}
