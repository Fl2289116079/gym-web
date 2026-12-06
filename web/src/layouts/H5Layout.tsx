/** 学员端 H5 布局：手机竖屏优先（PRD 4.11），底部 Tab 导航 */
import { Tabs } from 'antd'
import { HomeOutlined, FileTextOutlined, PayCircleOutlined, GiftOutlined } from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

/** H5 容器：最大宽 480px 居中，模拟手机视口 */
export default function H5Layout() {
  const navigate = useNavigate()
  const location = useLocation()
  const clear = useAuthStore((s) => s.clear)

  // 扫码签到确认页不带 Tab 栏
  const isCheckin = location.pathname.startsWith('/h5/checkin')

  const items = [
    { key: '/h5/home', label: '首页', icon: <HomeOutlined /> },
    { key: '/h5/records', label: '消课记录', icon: <FileTextOutlined /> },
    { key: '/h5/renewals', label: '续费记录', icon: <PayCircleOutlined /> },
    { key: '/h5/points', label: '积分', icon: <GiftOutlined /> },
  ]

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
      <Outlet />
      {!isCheckin && (
        <div style={{ position: 'fixed', bottom: 0, left: 0, right: 0, maxWidth: 480, margin: '0 auto' }}>
          <Tabs
            activeKey={location.pathname}
            items={items}
            centered
            tabBarStyle={{ background: '#fff', marginBottom: 0 }}
            onChange={(key) => navigate(key)}
          />
        </div>
      )}
      <div style={{ textAlign: 'center', padding: 12, color: '#86868B', fontSize: 12 }}>
        <a onClick={handleLogout}>退出登录</a>
      </div>
      <div style={{ height: isCheckin ? 24 : 60 }} />
    </div>
  )
}
