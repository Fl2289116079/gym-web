/** 深浅色模式下装饰元素的配色差（v2.0.0，PRD 5.1）：菜单/指标徽章、ECharts 坐标轴 */
import type { ThemeMode } from '@/stores/theme'

/**
 * 彩色图标徽章（侧边菜单 / 工作台指标）的底色按模式取值：
 * 浅色用固定的浅彩底；深色下浅彩底在暗背景上太刺眼，换成主色 18% 半透明（字色不变）
 */
export function chipColor(mode: ThemeMode, light: { fg: string; bg: string }): { fg: string; bg: string } {
  if (mode === 'light') return light
  return { fg: light.fg, bg: `${light.fg}2E` }
}

/** 深色模式下折线图坐标轴改浅色文字与暗色分隔线；浅色模式返回空对象走 ECharts 默认色。
 *  返回类型显式给出各键（可选），调用处才能与自己的 axisLabel（如金额格式化）做键级合并 */
export interface ChartAxisTheme {
  axisLabel?: { color: string }
  axisLine?: { lineStyle: { color: string } }
  splitLine?: { lineStyle: { color: string } }
}

export function chartAxisTheme(mode: ThemeMode): ChartAxisTheme {
  if (mode === 'light') return {}
  return {
    axisLabel: { color: '#A6ADC2' },
    axisLine: { lineStyle: { color: '#3A4054' } },
    splitLine: { lineStyle: { color: '#2B3040' } },
  }
}
