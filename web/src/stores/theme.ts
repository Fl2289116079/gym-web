/**
 * 界面深浅色（v2.0.0，PRD 5.1）：存 localStorage——深浅色是「这台浏览器」的偏好，不跟账号走。
 * mode 变化由 main.tsx 的 Root 同步到 antd 主题算法与 html data-theme 属性（index.css 的深色覆盖规则靠它切换）。
 */
import { create } from 'zustand'

export type ThemeMode = 'light' | 'dark'

interface ThemeState {
  mode: ThemeMode
  toggle: () => void
}

const STORAGE_KEY = 'gym-theme'

function initialMode(): ThemeMode {
  return localStorage.getItem(STORAGE_KEY) === 'dark' ? 'dark' : 'light'
}

export const useThemeStore = create<ThemeState>()((set) => ({
  mode: initialMode(),
  toggle: () =>
    set((s) => {
      const mode: ThemeMode = s.mode === 'dark' ? 'light' : 'dark'
      localStorage.setItem(STORAGE_KEY, mode)
      return { mode }
    }),
}))
