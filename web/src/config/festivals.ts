/** 节日彩蛋配置（PRD 4.16，v2.3.0）：纯前端展示层配置，后端零改动。
 *  公历节日按月日自动匹配；农历节日没有现成农历库，按年写死对应公历日期——
 *  每年年初把下一年的三行补上即可（春节/元宵/中秋），过期年份可顺手删掉。
 *  组件侧见 components/FestivalEgg（挂载在两个 Layout，登录后生效）。 */
import dayjs, { type Dayjs } from 'dayjs'

export interface FestivalConfig {
  /** 稳定 id：用于 localStorage 标记与 ?festival= 自测参数 */
  id: string
  /** 卡片标题（祝福语） */
  name: string
  /** 卡片副文案 */
  greeting: string
  /** 中央主 emoji */
  emoji: string
  /** 飘落粒子字符池（随机取用） */
  particles: string[]
  /** 主题色：卡片描边与标题色 */
  accentColor: string
  /** 是否命中某天（d 为当天零点起的 Dayjs） */
  match: (d: Dayjs) => boolean
}

/** 公历节日匹配：从 (month, day) 起连续 spanDays 天 */
function solar(month: number, day: number, spanDays = 1) {
  return (d: Dayjs) => d.month() + 1 === month && d.date() >= day && d.date() < day + spanDays
}

/** 农历节日匹配：按年写死公历日期表（'MM-DD'，可含多天） */
function lunar(datesByYear: Record<number, string[]>) {
  return (d: Dayjs) => {
    const days = datesByYear[d.year()]
    if (!days) return false
    const key = d.format('MM-DD')
    return days.includes(key)
  }
}

/** 节日清单：同日多节命中时取靠前的（数组顺序即优先级） */
export const FESTIVALS: FestivalConfig[] = [
  {
    id: 'christmas',
    name: '圣诞快乐',
    greeting: '愿你健康平安，考级晋级一路顺利 🥋',
    emoji: '🎄',
    particles: ['❄️', '❄️', '❄️', '⛄', '🔔', '🎁'],
    accentColor: '#C7382F',
    match: solar(12, 24, 3),
  },
  {
    id: 'new-year',
    name: '新年快乐',
    greeting: '愿新的一年，训练成果更上一层楼！',
    emoji: '🎊',
    particles: ['🎉', '✨', '🎊', '⭐'],
    accentColor: '#4F6BED',
    match: solar(1, 1),
  },
  {
    id: 'spring-festival',
    name: '新春快乐',
    greeting: '新的一年精神满满，训练带劲！🧧',
    emoji: '🧧',
    particles: ['🧧', '🏮', '✨', '🍊'],
    accentColor: '#D4380D',
    // 农历正月初一至初三。2027-02-06 为正月初一（2026 年的已过不配）；下一年在此补一行
    match: lunar({ 2027: ['02-06', '02-07', '02-08'] }),
  },
  {
    id: 'lantern-festival',
    name: '元宵快乐',
    greeting: '团圆甜甜，节节上课都带劲！',
    emoji: '🏮',
    particles: ['🏮', '🍬', '✨'],
    accentColor: '#E8751A',
    // 农历正月十五；下一年在此补一行
    match: lunar({ 2027: ['02-20'] }),
  },
  {
    id: 'childrens-day',
    name: '儿童节快乐',
    greeting: '祝努力训练的小朋友们节日快乐！🎈',
    emoji: '🎈',
    particles: ['🎈', '🍭', '⭐', '🎪'],
    accentColor: '#F5222D',
    match: solar(6, 1),
  },
  {
    id: 'mid-autumn',
    name: '中秋快乐',
    greeting: '月圆人团圆，健康又快乐 🌕',
    emoji: '🥮',
    particles: ['🥮', '🌕', '🏮', '✨'],
    accentColor: '#D48806',
    // 农历八月十五；下一年在此补一行
    match: lunar({ 2027: ['09-15'] }),
  },
  {
    id: 'national-day',
    name: '国庆快乐',
    greeting: '假期愉快，休整好了充满电再来训练！',
    emoji: '🎆',
    particles: ['🎆', '✨', '🎇', '⭐'],
    accentColor: '#CF1322',
    match: solar(10, 1, 3),
  },
]

/** 解析 ?festival=<id> 自测参数（PRD 4.16 规则 5）：命中则强制返回该节日（忽略日期与已播标记） */
function debugFestival(): FestivalConfig | null {
  if (typeof window === 'undefined') return null
  const id = new URLSearchParams(window.location.search).get('festival')
  if (!id) return null
  return FESTIVALS.find((f) => f.id === id) ?? null
}

/** 当天命中的节日（配置顺序优先）；?festival= 存在时无视日期强制生效 */
export function resolveFestival(d: Dayjs = dayjs()): FestivalConfig | null {
  return debugFestival() ?? FESTIVALS.find((f) => f.match(d)) ?? null
}
