/** 学员端 H5 布局：手机竖屏优先（PRD 4.11）。
 *  v2.1.0（PRD V2.9）：导航按设备分流——触屏设备（手机/平板）为屏幕底部 TabBar（拇指热区），
 *  电脑打开仍是 v1.8 的顶部标签栏形态；底色改用主题 token 跟随深浅色（深浅偏好是全站一个 localStorage）。
 *  右上角「退出登录」「改密码」在触屏设备收窄为图标按钮（悬停文案不变） */
import { useEffect, useMemo } from 'react'
import { Button, Space, Tabs, Tooltip, Typography } from 'antd'
import { HomeOutlined, FileTextOutlined, PayCircleOutlined, GiftOutlined, LogoutOutlined, CalendarOutlined, KeyOutlined, FireOutlined } from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { SafeArea, TabBar } from 'antd-mobile'
import { authApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { useConfigStore } from '@/stores/config'
import { useActivityStore } from '@/stores/activity'
import { useThemeStore } from '@/stores/theme'
import { useIsTouchDevice } from '@/utils/device'
import NotificationBell from '@/components/NotificationBell'
import FestivalEgg from '@/components/FestivalEgg'

const { Text } = Typography
const SYSTEM_TITLE = '教务统一管理系统'

const ITEMS = [
  { key: '/h5/home', label: '首页', icon: <HomeOutlined /> },
  { key: '/h5/records', label: '消课记录', icon: <FileTextOutlined /> },
  { key: '/h5/renewals', label: '续费记录', icon: <PayCircleOutlined /> },
  { key: '/h5/points', label: '积分', icon: <GiftOutlined /> },
  // 约课 / 调课（v1.5.0）
  { key: '/h5/booking', label: '约课', icon: <CalendarOutlined /> },
]

export default function H5Layout() {
  const navigate = useNavigate()
  const location = useLocation()
  const clear = useAuthStore((s) => s.clear)
  const loadConfig = useConfigStore((s) => s.load)
  const loadActivity = useActivityStore((s) => s.load)
  const activityVisible = useActivityStore((s) => s.visible)
  const isTouch = useIsTouchDevice()
  const dark = useThemeStore((s) => s.mode) === 'dark'
  const surface = dark ? '#161821' : '#fff'
  const pageBg = dark ? '#14161f' : '#F5F5F7'
  const borderColor = dark ? '#262A38' : '#f0f0f0'

  // 活动可见性与阈值同节奏刷新：超管在管理端改配置，学员端切页/聚焦即生效
  useEffect(() => {
    loadConfig()
    loadActivity()
  }, [loadConfig, loadActivity, location.pathname])

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } finally {
      clear()
      navigate('/login', { replace: true })
    }
  }

  // 活动开放给学员时（v2.3.1）：电脑标签栏追加「篝火晚会」项；触屏设备不挤 TabBar，用右下角悬浮钮（下方）
  const navItems = useMemo(
    () => (activityVisible ? [...ITEMS, { key: '/h5/bonfire', label: '篝火晚会', icon: <FireOutlined /> }] : ITEMS),
    [activityVisible],
  )

  return (
    <div
      style={{
        maxWidth: 480,
        margin: '0 auto',
        minHeight: '100vh',
        background: pageBg,
        // 触屏设备给底部 TabBar 让位（高度 52 + 安全区，与 index.css 的 TabBar 样式同值）
        paddingBottom: isTouch ? 'calc(52px + env(safe-area-inset-bottom))' : undefined,
      }}
    >
      <div style={{ position: 'sticky', top: 0, zIndex: 10, background: surface, borderBottom: `1px solid ${borderColor}` }}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 8,
            padding: '8px 12px 0',
          }}
        >
          <Text strong style={{ fontSize: 15, color: dark ? '#E8EAF2' : undefined }}> {SYSTEM_TITLE}</Text>
          <Space size={4}>
            {/* 站内通知（v1.5.0）：候补成功、自动签到结果 */}
            <NotificationBell size="small" />
            {/* 修改密码（v1.7.0）：与登录页共用的 /password 页。触屏设备收窄为图标（v2.1.0） */}
            {isTouch ? (
              <>
                <Tooltip title="改密码">
                  <Button size="small" aria-label="改密码" icon={<KeyOutlined />} onClick={() => navigate('/password')} />
                </Tooltip>
                <Tooltip title="退出登录">
                  <Button size="small" aria-label="退出登录" icon={<LogoutOutlined />} onClick={handleLogout} />
                </Tooltip>
              </>
            ) : (
              <>
                <Button size="small" icon={<KeyOutlined />} onClick={() => navigate('/password')}>
                  改密码
                </Button>
                <Button size="small" icon={<LogoutOutlined />} onClick={handleLogout}>
                  退出登录
                </Button>
              </>
            )}
          </Space>
        </div>
        {isTouch ? null : (
          /* 电脑打开：保持 v1.8 顶部标签栏形态（PRD V2.9 设备分流） */
          <Tabs
            className="h5-tabs"
            activeKey={location.pathname}
            items={navItems}
            centered
            size="small"
            tabBarStyle={{ marginBottom: 0 }}
            onChange={(key) => navigate(key)}
          />
        )}
      </div>
      <Outlet />
      {/* 节日彩蛋（PRD 4.16）：fixed 装饰层，不占布局流 */}
      <FestivalEgg />
      {/* 篝火晚会活动入口（v2.3.1）：触屏设备右下角悬浮钮，避开底部 TabBar 与安全区 */}
      {activityVisible && isTouch && (
        <button type="button" className="h5-activity-fab" aria-label="篝火晚会" onClick={() => navigate('/h5/bonfire')}>
          <FireOutlined /> 篝火晚会
        </button>
      )}
      {isTouch && (
        /* 触屏设备：底部 TabBar（五项入口与顶部标签栏相同，PRD V2.9；样式与底色见 index.css gym-tabbar） */
        <div className="gym-tabbar-wrap gym-tabbar" style={{ position: 'fixed', left: 0, right: 0, bottom: 0, zIndex: 100 }}>
          <TabBar activeKey={location.pathname} onChange={(key) => navigate(key)}>
            {ITEMS.map((i) => (
              <TabBar.Item key={i.key} icon={i.icon} title={i.label} />
            ))}
          </TabBar>
          <SafeArea position="bottom" />
        </div>
      )}
    </div>
  )
}
