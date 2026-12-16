/** 学员端 H5 布局：手机竖屏优先（PRD 4.11）。
 *  导航栏放在页面顶部（v1.2.0「菜单上移」：固定在底部时容易被手机浏览器的工具栏挡住，不方便看），
 *  右上角是带边框的「退出登录」按钮（原来是一行灰色文字，鼠标移上去没有手型、也看不出能点） */
import { useEffect } from 'react'
import { Button, Space, Tabs, Typography } from 'antd'
import { HomeOutlined, FileTextOutlined, PayCircleOutlined, GiftOutlined, LogoutOutlined, CalendarOutlined, KeyOutlined } from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { useConfigStore } from '@/stores/config'
import NotificationBell from '@/components/NotificationBell'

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

  useEffect(() => {
    loadConfig()
  }, [loadConfig, location.pathname])

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } finally {
      clear()
      navigate('/login', { replace: true })
    }
  }

  return (
    <div style={{ maxWidth: 480, margin: '0 auto', minHeight: '100vh', background: '#F5F5F7' }}>
      <div style={{ position: 'sticky', top: 0, zIndex: 10, background: '#fff', borderBottom: '1px solid #f0f0f0' }}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 8,
            padding: '8px 12px 0',
          }}
        >
          <Text strong style={{ fontSize: 15 }}> {SYSTEM_TITLE}</Text>
          <Space size={4}>
            {/* 站内通知（v1.5.0）：候补成功、自动签到结果 */}
            <NotificationBell size="small" />
            {/* 修改密码（v1.7.0）：与登录页共用的 /password 页 */}
            <Button size="small" icon={<KeyOutlined />} onClick={() => navigate('/password')}>
              改密码
            </Button>
            <Button size="small" icon={<LogoutOutlined />} onClick={handleLogout}>
              退出登录
            </Button>
          </Space>
        </div>
        <Tabs
          className="h5-tabs"
          activeKey={location.pathname}
          items={ITEMS}
          centered
          size="small"
          tabBarStyle={{ marginBottom: 0 }}
          onChange={(key) => navigate(key)}
        />
      </div>
      <Outlet />
    </div>
  )
}
