/** 管理端布局：侧边菜单按角色生成（PRD 附录 C 菜单规则）；
 *  手机窄屏侧边栏收进抽屉，由顶栏菜单按钮唤出（PRD NFR-09 手机浏览器可用） */
import { useMemo, useState } from 'react'
import { Button, Drawer, Dropdown, Layout, Menu, Space } from 'antd'
import {
  DashboardOutlined, TeamOutlined, UserOutlined, CheckSquareOutlined,
  FileSearchOutlined, ExportOutlined, SettingOutlined, LineChartOutlined,
  UsergroupDeleteOutlined, LogoutOutlined, KeyOutlined, MenuOutlined,
} from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/auth'
import { ROLE_LABEL } from '@/types'
import { useIsMobile } from '@/utils/responsive'

const { Sider, Header, Content } = Layout

/** 按角色的菜单项（PRD 附录 C：教练=工作台/消课签到/学员/记录；分馆长=全部业务+系统管理） */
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
  const isMobile = useIsMobile()
  const [menuOpen, setMenuOpen] = useState(false)

  const selectedKey = location.pathname
  // 系统管理子路由统一高亮
  const openKeys = location.pathname.startsWith('/system') ? ['/system'] : []

  /** 手机抽屉菜单的展开项：抽屉常驻不卸载（见 forceRender），所以改为受控，每次打开按当前路由重置 */
  const [drawerOpenKeys, setDrawerOpenKeys] = useState<string[]>(openKeys)

  const openMenu = () => {
    setDrawerOpenKeys(openKeys)
    setMenuOpen(true)
  }

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } finally {
      clear()
      navigate('/login', { replace: true })
    }
  }

  /** 选中菜单后跳转；手机抽屉菜单跳转后自动收起 */
  const goTo = (key: string) => {
    navigate(key)
    setMenuOpen(false)
  }

  const menuProps = {
    mode: 'inline' as const,
    selectedKeys: [selectedKey],
    items,
    onClick: ({ key }: { key: string }) => goTo(key),
  }

  return (
    <Layout className="fill-viewport">
      {isMobile ? (
        // 抽屉常驻挂载、不随关闭卸载（原先 destroyOnHidden）：整棵抽屉加菜单现场挂载会卡住滑入动画的第一帧，手机上就是那一下卡顿
        <Drawer
          placement="left"
          open={menuOpen}
          width={256}
          title="教务系统"
          onClose={() => setMenuOpen(false)}
          forceRender
          styles={{ body: { padding: 0 } }}
        >
          <Menu {...menuProps} openKeys={drawerOpenKeys} onOpenChange={(keys) => setDrawerOpenKeys(keys)} />
        </Drawer>
      ) : (
        <Sider theme="light" width={200} style={{ borderRight: '1px solid #f0f0f0' }}>
          <div style={{ padding: '20px 16px', fontSize: 16, fontWeight: 700, color: '#1D1D1F' }}>
            教务系统
          </div>
          <Menu {...menuProps} defaultOpenKeys={openKeys} />
        </Sider>
      )}
      <Layout>
        <Header
          style={{
            background: '#fff',
            borderBottom: '1px solid #f0f0f0',
            display: 'flex',
            justifyContent: isMobile ? 'space-between' : 'flex-end',
            alignItems: 'center',
            padding: isMobile ? '0 8px 0 4px' : '0 24px',
            height: isMobile ? 56 : undefined,
            lineHeight: isMobile ? '56px' : undefined,
          }}
        >
          {isMobile && (
            <Button
              type="text"
              aria-label="打开菜单"
              icon={<MenuOutlined style={{ fontSize: 18 }} />}
              onClick={openMenu}
            />
          )}
          <Space>
            <KeyOutlined
              title="修改密码"
              style={{ cursor: 'pointer' }}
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
        <Content style={{ padding: isMobile ? 12 : 24, background: '#F5F5F7', overflow: 'auto' }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}
