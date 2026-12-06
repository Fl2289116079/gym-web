/** 响应式工具（PRD NFR-09：管理端手机浏览器可用） */
import { useEffect, useState } from 'react'
import type { ColumnsType } from 'antd/es/table'

/** 与 antd lg 断点、页面内左右分栏（Col lg）一致：窄于 992px 视为窄屏（手机、竖屏平板）。
 *  取 992 而非 768：768 宽时走桌面布局，200px 侧边栏会占掉四分之一屏，表格列被挤成竖排 */
const NARROW_QUERY = '(max-width: 991.98px)'

/** 是否窄屏（手机、竖屏平板）。初值同步取自 matchMedia，首屏即按正确布局渲染，避免先宽屏后窄屏闪动 */
export function useIsMobile(): boolean {
  const [isMobile, setIsMobile] = useState(() => window.matchMedia(NARROW_QUERY).matches)

  useEffect(() => {
    const mq = window.matchMedia(NARROW_QUERY)
    const onChange = (e: MediaQueryListEvent) => setIsMobile(e.matches)
    mq.addEventListener('change', onChange)
    return () => mq.removeEventListener('change', onChange)
  }, [])

  return isMobile
}

/** 手机窄屏的表格列：操作列（key === 'op'）挪到首列之后，并取消右侧固定。
 *  固定在右侧的操作列（学员表 250px）会盖住窄屏大半可视区，不固定则要横滑到最右才够得着 */
export function mobileColumns<T>(columns: ColumnsType<T>): ColumnsType<T> {
  const op = columns.find((c) => c.key === 'op')
  if (!op) return columns
  const rest = columns.filter((c) => c !== op)
  return [rest[0], { ...op, fixed: undefined }, ...rest.slice(1)]
}
