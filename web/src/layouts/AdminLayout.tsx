/** 管理端布局：侧边菜单按角色生成（PRD 附录 C 菜单规则） */
import { useMemo } from 'react'
import { Layout, Menu, Dropdown, Button, Space } from 'antd'
import {
  DashboardOutlined, TeamOutlined, UserOutlined, CheckSquareOutlined,
  FileSearchOutlined, ExportOutlined, SettingOutlined, LineChartOutlined,
  UsergroupDeleteOutlined, LogoutOutlined, KeyOutlined,
} from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/auth'
import { ROLE_LABEL } from '@/types'

const { Sider, Header, Content } = Layout

/** 按角色的菜单项（PRD 附录 C：教练=工作台/消课签到/学员/记录；分管长=全部业务+系统管理） */
function useMenuItems() {
  const { user } = useAuthStore()
  const role = user?.role
  return useMemo(() => {
    const items = [
      { key: '/', icon: <DashboardOutlined />, label: '工作台', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH'] },
      { key: '/students', icon: <TeamOutlined />, label: role === 'COACH' ? '我的学员' : '学员管理', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH'] },
      { key: '/consume', icon: <CheckSquareOutlined />, label: '消课签到', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH'] },
      { key: '/consume/scan', icon: <UsergroupDeleteOutlined />, label: '课堂签到', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH'] },
      { key: '/records', icon: <FileSearchOutlined />, label: '消课记录', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH'] },
      { key: '/coaches', icon: <UserOutlined />, label: '教练管理', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN'] },
      { key: '/reports', icon: <LineChartOutlined />, label: '汇总报表', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN'] },
      { key: '/export', icon: <ExportOutlined />, label: '数据导出', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN'] },
      { key: '/system', icon: <SettingOutlined />, label: '系统管理', roles: ['SUPER_ADMIN', 'BRANCH_ADMIN'], children: [
        { key: '/system/users', label: '账号管理' },
        { key: '/system/dict', label: '字典管理' },
        { key: '/system/config', label: '阈值配置' },
        { key: '/system/logs', label: '操作日志' },
      ] },
    ]
    return items
      .filter((i) => (i as { roles: string[] }).roles.includes(role ?? ''))
      .map(({ key, icon, label, ...rest }) => {
        if ('children' in (rest as object)) {
          return { key, icon, label, children: (rest as { children: unknown }).children }
        }
        return { key, icon, label }
      })
  }, [role])
}

export default function AdminLayout() {
  const { user, clear } = useAuthStore()
  const navigate = useNavigate()
  const location = useLocation()
  const items = useMenuItems()

  const selectedKey = location.pathname
  // 系统管理子路由统一高亮
  const openKeys = location.pathname.startsWith('/system') ? ['/system'] : []

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } finally {
      clear()
      navigate('/login', { replace: true })
    }
  }

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider theme="light" width={200} style={{ borderRight: '1px solid #f0f0f0' }}>
        <div style={{ padding: '20px 16px', fontSize: 16, fontWeight: 700, color: '#1D1D1F' }}>
          跆拳道馆销课签到系统
        </div>
        <Menu
          mode="inline"
          selectedKeys={[selectedKey]}
          defaultOpenKeys={openKeys}
          items={items}
          onClick={({ key }) => navigate(key)}
        />
      </Sider>
      <Layout>
        <Header
          style={{
            background: '#fff',
            borderBottom: '1px solid #f0f0f0',
            display: 'flex',
            justifyContent: 'flex-end',
            alignItems: 'center',
            padding: '0 24px',
          }}
        >
          <Space>
            <KeyOutlined
              title={user?.mustChangePwd ? '请先修改初始密码' : undefined}
              style={{ color: user?.mustChangePwd ? '#faad14' : undefined, cursor: 'pointer' }}
              onClick={() => navigate('/password')}
            />
            <Dropdown
              menu={{
                items: [
                  { key: 'profile', label: `${ROLE_LABEL[user?.role ?? 'STUDENT']} · ${user?.realName ?? ''}`, disabled: true },
                  { type: 'divider' },
                  { key: 'logout', icon: <LogoutOutlined />, label: '退出登录', onClick: handleLogout },
                ],
              }}
            >
              <Button type="text">
                <Space>
                  <UserOutlined />
                  {user?.realName}
                </Space>
              </Button>
            </Dropdown>
          </Space>
        </Header>
        <Content style={{ padding: 24, background: '#F5F5F7', overflow: 'auto' }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}
