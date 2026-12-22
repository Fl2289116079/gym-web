/** 设备识别（PRD V2.9 附录 C 总原则）：动态识别登录设备决定整端 UI 形态——
 *  触屏设备（手机/平板）一律给移动端 UI（底部 TabBar、卡片列表、全屏抽屉），
 *  电脑一律给桌面 UI（侧边栏、表格），与窗口宽窄无关；同一账号功能与数据完全一致。
 *  判定依据：主指针是否为粗指针（触屏）为主，UA 兜底；iPadOS 桌面模式 UA 与 macOS 相同，靠多点触控识别。
 *  浏览器开发者工具的手机模拟会同时上报粗指针与触屏 UA，按移动端处理（也方便开发自测）。 */
import { useEffect, useState } from 'react'

function detectTouch(): boolean {
  if (typeof window === 'undefined') return false
  // 手动覆盖（支持排障 / 桌面上预览另一端形态）：localStorage 设 gym-device-override = mobile | pc
  try {
    const forced = window.localStorage.getItem('gym-device-override')
    if (forced === 'mobile') return true
    if (forced === 'pc') return false
  } catch { /* localStorage 不可用时按自动识别 */ }
  if (window.matchMedia?.('(pointer: coarse)').matches) return true
  if (/Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent)) return true
  // iPadOS 13+ 默认桌面模式：UA 与 macOS 相同，但保留多点触控
  return navigator.maxTouchPoints > 1 && /Macintosh/i.test(navigator.userAgent)
}

/** 是否触屏设备（手机/平板）——非响应式读取。给弹窗宽度等挂载时算一次的场景用 */
export function isTouchDevice(): boolean {
  return detectTouch()
}

/** 是否触屏设备（手机/平板）。初值同步判定，首屏即按正确形态渲染，避免先桌面后移动的闪动；
 *  平板插拔鼠标等主指针变化的边缘情形经 matchMedia 变更跟随 */
export function useIsTouchDevice(): boolean {
  const [touch, setTouch] = useState(detectTouch)

  useEffect(() => {
    const mq = window.matchMedia('(pointer: coarse)')
    const onChange = () => setTouch(detectTouch())
    mq.addEventListener('change', onChange)
    return () => mq.removeEventListener('change', onChange)
  }, [])

  return touch
}

/** iOS 安全区（刘海屏底部横条）：CSS 直接可用 env(safe-area-inset-bottom)，无 JS 需要 */
export const SAFE_AREA_BOTTOM = 'env(safe-area-inset-bottom, 0px)'
