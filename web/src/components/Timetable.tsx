/** 周课表（v1.5.0）：行是上课时间，列是周一到周日。
 *  排课页的课程总表（分馆长及以上，每个班显示上课教练姓名和学员数量）与教练工作台的「我的课表」共用同一套排版。
 *  用手写的 table 而不是 antd Table：要 table-layout: fixed 加窄屏压缩字号，保证在手机屏幕宽度内放得下，不用横向滑动 */
import { Empty, Spin, Tag, theme as antdTheme } from 'antd'
import type { CSSProperties, ReactNode } from 'react'
import { WEEKDAY_NAMES, type Timetable as TimetableData, type TimetableCell } from '@/types'
import { useIsMobile } from '@/utils/responsive'
import { useThemeStore } from '@/stores/theme'

/** 班级底色：按班级 ID 取，同一个班在各处颜色一致；都是浅色底，文字用深色 */
const PALETTE = ['#E6F4FF', '#F6FFED', '#FFF7E6', '#F9F0FF', '#E6FFFB', '#FFF1F0', '#FCFFE6', '#F0F5FF', '#FFE7BA', '#D3ADF7']
const tintOf = (id: number | string): string => PALETTE[Number(id) % PALETTE.length]

/** 人数文案：有限额写「已报/上限」，不限人数只写人数 */
export function countText(c: { capacity: number | null; studentCount: number }): string {
  return c.capacity ? `${c.studentCount}/${c.capacity}人` : `${c.studentCount}人`
}

/** 「周几 起止时间」：所有体现上课时间的地方前面都带周几（V5.0 需求文档） */
export function lessonTimeText(c: { weekday: number; startTime: string; endTime: string }): string {
  return `${WEEKDAY_NAMES[c.weekday]} ${c.startTime}–${c.endTime}`
}

type Props = {
  data: TimetableData | null
  loading?: boolean
  /** 格子里显示上课教练姓名（课程总表）；教练看自己的课表时不重复显示 */
  showCoach?: boolean
  emptyText?: ReactNode
  /** 点某个格子（某个班）；date 是这一格的上课日期 */
  onSelect?: (cell: TimetableCell, date: string) => void
}

function localToday(): string {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

export default function Timetable({ data, loading, showCoach, emptyText = '这一周没有排课', onSelect }: Props) {
  // 窄屏压缩表头和格子里的文字，七列在手机屏幕宽度内放得下
  const compact = useIsMobile()
  // 表头/边框/今日列的颜色用主题 token：深浅色模式自动切换（v2.0.0，PRD 5.1）
  const { token } = antdTheme.useToken()
  // 深色模式下班级浅彩色块整体太亮：底色换半透明版、副文字换浅色；今日列用低透明度主色（token 推导的底色偏亮）
  const dark = useThemeStore((s) => s.mode) === 'dark'
  const subText = dark ? 'rgba(230, 232, 242, 0.72)' : '#595959'

  if (!data) {
    return (
      <div style={{ textAlign: 'center', padding: '32px 0' }}>
        {loading ? <Spin /> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={emptyText} />}
      </div>
    )
  }

  const today = localToday()
  const cellMap = new Map<string, TimetableCell[]>()
  data.cells.forEach((c) => {
    const key = `${c.weekday}|${c.startTime}`
    cellMap.set(key, [...(cellMap.get(key) ?? []), c])
  })

  const thStyle: CSSProperties = {
    fontWeight: 600,
    fontSize: compact ? 12 : 13,
    whiteSpace: 'nowrap',
    padding: compact ? '5px 0' : '6px 4px',
    textAlign: 'center',
    background: token.colorFillQuaternary,
    color: token.colorTextSecondary,
  }

  return (
    <table style={{ tableLayout: 'fixed', width: '100%', borderCollapse: 'collapse', fontSize: compact ? 12 : 13 }}>
      <thead>
        <tr>
          <th style={{ ...thStyle, width: compact ? 38 : 104 }}>时间</th>
          {data.days.map((d, i) => {
            const isToday = d === today
            return (
              <th key={d} style={{ ...thStyle, ...(isToday ? { color: token.colorPrimary, background: dark ? 'rgba(79, 107, 237, 0.28)' : token.colorPrimaryBg } : {}) }}>
                {WEEKDAY_NAMES[i + 1]}
                {!compact && (
                  <span style={{ fontWeight: 400, marginLeft: 4 }}>
                    {Number(d.slice(5, 7))}/{Number(d.slice(8))}
                  </span>
                )}
              </th>
            )
          })}
        </tr>
      </thead>
      <tbody>
        {data.slots.length === 0 && (
          <tr>
            <td colSpan={8} style={{ textAlign: 'center', color: token.colorTextTertiary, padding: 24 }}>{emptyText}</td>
          </tr>
        )}
        {data.slots.map((slot) => (
          <tr key={slot.startTime}>
            <th style={{ ...thStyle, verticalAlign: 'top', paddingTop: 8 }}>{compact ? slot.startTime : slot.label}</th>
            {data.days.map((d, i) => {
              const cells = cellMap.get(`${i + 1}|${slot.startTime}`) ?? []
              return (
                <td
                  key={d}
                  style={{
                    border: `1px solid ${token.colorBorderSecondary}`,
                    padding: compact ? 2 : 2,
                    height: compact ? 56 : 62,
                    verticalAlign: 'top',
                    background: d === today ? (dark ? 'rgba(79, 107, 237, 0.12)' : token.colorPrimaryBg) : undefined,
                  }}
                >
                  {cells.map((c) => {
                    // 这一行的课结束时间不一样时，行标题只有开始时间，格子里补上下课时间
                    const showEnd = slot.label !== `${c.startTime}–${c.endTime}`
                    return (
                      <div
                        key={String(c.classId)}
                        onClick={() => onSelect?.(c, d)}
                        style={{
                          // 浅色：浅彩底深字；深色：同一色相的半透明底 + 浅字，避免色块在暗底上过亮
                          background: dark ? `${tintOf(c.classId)}55` : tintOf(c.classId),
                          borderRadius: 4,
                          padding: compact ? '4px 4px' : '4px 6px',
                          marginBottom: 2,
                          cursor: onSelect ? 'pointer' : undefined,
                          lineHeight: 1.35,
                          // 触屏优化（v2.1.0）：不再 break-all 竖排断字，超宽行省略号——格子高度稳定、文字可读
                          overflow: 'hidden',
                        }}
                      >
                        <div style={{ fontWeight: 600, fontSize: compact ? 12 : undefined, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                          {c.project}
                        </div>
                        {showEnd && <div style={{ color: subText, whiteSpace: 'nowrap' }}>{compact ? `至${c.endTime}` : `${c.startTime}–${c.endTime}`}</div>}
                        {showCoach && c.coachName && <div style={{ color: subText, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{c.coachName}</div>}
                        <div style={{ color: subText, whiteSpace: 'nowrap' }}>{countText(c)}</div>
                      </div>
                    )
                  })}
                </td>
              )
            })}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** 班级下拉选项文案：「周几 起止时间 课程类型 · 教练」（新增 / 编辑学员的「课程时间」） */
export function classLabel(c: { weekday: number; startTime: string; endTime: string; project: string; coachName?: string | null }): string {
  return `${WEEKDAY_NAMES[c.weekday]} ${c.startTime}–${c.endTime} ${c.project}${c.coachName ? ` · ${c.coachName}` : ''}`
}

/** 班级人数与最高人数（课程详情头部用） */
export function CapacityTag({ capacity, count }: { capacity: number | null; count: number }) {
  return <Tag>{capacity ? `最高 ${capacity} 人 · 已报 ${count} 人` : `不限人数 · 已报 ${count} 人`}</Tag>
}
