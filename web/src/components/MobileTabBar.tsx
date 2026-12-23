/** 管理端触屏设备底部导航（PRD V2.9 附录 C）：四个高频入口直达，其余菜单收进「更多」面板。
 *  菜单与桌面侧边栏同源（AdminLayout 按登录角色过滤后传入），仅交互形态不同 */
import { useMemo, useState } from 'react'
import { Popup, SafeArea, TabBar } from 'antd-mobile'
import { AppstoreOutlined } from '@ant-design/icons'
import { useLocation, useNavigate } from 'react-router-dom'
import { SAFE_AREA_BOTTOM } from '@/utils/device'
import { useThemeStore } from '@/stores/theme'

export type MobileMenuItem = {
  key: string
  label: string
  icon: React.ReactNode
  /** 「更多」宫格里彩色图标徽章的配色（与侧边菜单徽章同源）；不传用中性灰底 */
  chipBg?: string
  chipFg?: string
}

/** 直达的四个高频入口（教练最高频：工作台看今日课、消课签到、我的学员、课表） */
const CORE_KEYS = ['/', '/consume', '/students', '/schedule']

/** TabBar 固定高度：页面预留底部空间、消课页底部操作条上移都按这个值算（index.css 同步） */
export const TABBAR_HEIGHT = 52

export default function MobileTabBar({ items }: { items: MobileMenuItem[] }) {
  const navigate = useNavigate()
  const location = useLocation()
  const [moreOpen, setMoreOpen] = useState(false)
  const dark = useThemeStore((s) => s.mode) === 'dark'

  const core = useMemo(
    () => CORE_KEYS.map((k) => items.find((i) => i.key === k)).filter(Boolean) as MobileMenuItem[],
    [items],
  )
  const more = useMemo(() => items.filter((i) => !CORE_KEYS.includes(i.key)), [items])
  // 当前页不在直达四项里时「更多」保持选中态，用户知道自己在哪个分区
  const active = core.some((i) => i.key === location.pathname) ? location.pathname : 'more'

  const go = (key: string) => {
    setMoreOpen(false)
    navigate(key)
  }

  return (
    <>
      <div
        className="gym-tabbar-wrap gym-tabbar"
        style={{
          position: 'fixed',
          left: 0,
          right: 0,
          bottom: 0,
          zIndex: 100,
        }}
      >
        {/* 切换/导航挂在 Item 自带的 onClick 上（antd-mobile 无条件触发）；不能用 TabBar 的
            onChange——activeKey 受控时点已选中项（如非核心页上的「更多」）不触发 onChange，
            v2.2.0 修：之前在消课记录/积分等页点「更多」面板打不开 */}
        <TabBar activeKey={active}>
          {core.map((i) => (
            <TabBar.Item key={i.key} icon={i.icon} title={i.label} onClick={() => go(i.key)} />
          ))}
          <TabBar.Item key="more" icon={<AppstoreOutlined />} title="更多" onClick={() => setMoreOpen((v) => !v)} />
        </TabBar>
        <SafeArea position="bottom" />
      </div>

      <Popup
        visible={moreOpen}
        onMaskClick={() => setMoreOpen(false)}
        bodyClassName="gym-more-popup"
      >
        {/* 圆角白面板做在内部普通 div 上（gym-more-sheet）：部分移动内核（微信 X5 / 旧 WKWebView）
            对 fixed 定位层自身的背景圆角渲染不可靠——真机上出现「左圆右直」；普通流元素的圆角全平台一致 */}
        <div className="gym-more-sheet">
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(4, 1fr)',
              gap: '14px 8px',
              padding: '16px 16px 14px',
            }}
          >
            {more.map((i) => (
              <div
                key={i.key}
                onClick={() => go(i.key)}
                style={{
                  display: 'flex',
                  flexDirection: 'column',
                  alignItems: 'center',
                  gap: 6,
                  cursor: 'pointer',
                  fontSize: 12,
                  color: 'var(--adm-color-text)',
                }}
              >
                {/* 「更多」格子用与侧边菜单同源的彩色图标徽章；未配色的用中性灰底兜底 */}
                <span
                  className="menu-chip"
                  style={{
                    width: 40,
                    height: 40,
                    fontSize: 18,
                    borderRadius: 11,
                    background: i.chipBg ?? (dark ? 'rgba(148, 163, 184, 0.18)' : '#EEF1F6'),
                    color: i.chipFg,
                  }}
                >
                  {i.icon}
                </span>
                {i.label}
              </div>
            ))}
          </div>
          <SafeArea position="bottom" />
        </div>
      </Popup>
    </>
  )
}

/** 触屏设备页面内容区要给 TabBar 让出的底部空间（高度 + 安全区） */
export const TABBAR_OFFSET = `calc(${TABBAR_HEIGHT}px + ${SAFE_AREA_BOTTOM})`
