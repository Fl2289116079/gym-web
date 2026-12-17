/** 管理端布局：侧边菜单按角色生成（PRD 附录 C 菜单规则）；
 *  手机窄屏侧边栏收进抽屉，由顶栏菜单按钮唤出（PRD NFR-09 手机浏览器可用） */
import { useEffect, useMemo, useState } from 'react'
import { Button, Drawer, Dropdown, Layout, Menu, Space } from 'antd'
import {
  DashboardOutlined, TeamOutlined, UserOutlined, CheckSquareOutlined,
  FileSearchOutlined, ExportOutlined, SettingOutlined, LineChartOutlined,
  LogoutOutlined, KeyOutlined, MenuOutlined, CalendarOutlined, GiftOutlined,
} from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { useAuthStore } from '@/stores/auth'
import { useConfigStore } from '@/stores/config'
import { authApi } from '@/api/auth'
import { ROLE_LABEL } from '@/types'
import { useIsMobile } from '@/utils/responsive'
import MonthlyBackupReminder from '@/components/MonthlyBackupReminder'
import NotificationBell from '@/components/NotificationBell'

const { Sider, Header, Content } = Layout

/** 界面名称（PRD 4.1 规则 7）：登录页、浏览器标签页、左侧导航顶部三处同名 */
export const SYSTEM_TITLE = '教务统一管理系统'

const ALL_STAFF = ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH']
const MANAGERS = ['SUPER_ADMIN', 'BRANCH_ADMIN']

type MenuDef = { key: string; icon?: React.ReactNode; label: string; roles: string[]; children?: MenuDef[] }
/** 交给 Menu 的项：已按角色过滤，不带 roles */
type MenuItem = { key: string; icon?: React.ReactNode; label: string; children?: MenuItem[] }

/** 按角色的菜单项（PRD 附录 C：教练=工作台/我的学员/消课签到/记录/排课/积分；分馆长与超管另有管理项） */
const MENU: MenuDef[] = [
  { key: '/', icon: <DashboardOutlined />, label: '工作台', roles: ALL_STAFF },
  {
    key: '/students', icon: <TeamOutlined />, label: '学员管理', roles: ALL_STAFF,
    // 教练的菜单文案在下方按角色替换
  },
  { key: '/consume', icon: <CheckSquareOutlined />, label: '消课签到', roles: ALL_STAFF },
  { key: '/records', icon: <FileSearchOutlined />, label: '消课记录', roles: ALL_STAFF },
  { key: '/schedule', icon: <CalendarOutlined />, label: '排课', roles: ALL_STAFF },
  { key: '/points', icon: <GiftOutlined />, label: '积分', roles: ALL_STAFF },
  { key: '/coaches', icon: <UserOutlined />, label: '教练管理', roles: MANAGERS },
  { key: '/reports', icon: <LineChartOutlined />, label: '汇总报表', roles: MANAGERS },
  { key: '/export', icon: <ExportOutlined />, label: '数据导出', roles: MANAGERS },
  {
    key: '/system', icon: <SettingOutlined />, label: '系统管理', roles: MANAGERS, children: [
      { key: '/system/users', label: '账号管理', roles: MANAGERS },
      { key: '/system/dict', label: '字典管理', roles: MANAGERS },
      { key: '/system/config', label: '阈值配置', roles: MANAGERS },
      // 分馆管理、操作日志与更新日志/回档仅超管可见（服务端同步限定）
      { key: '/system/branches', label: '分馆管理', roles: ['SUPER_ADMIN'] },
      { key: '/system/logs', label: '操作日志', roles: ['SUPER_ADMIN'] },
      { key: '/system/versions', label: '更新日志与回档', roles: ['SUPER_ADMIN'] },
    ],
  },
]

function visible(defs: MenuDef[], role: string): MenuItem[] {
  return defs
    .filter((d) => d.roles.includes(role))
    .map(({ key, icon, label, children }) => {
      if (children) {
        return { key, icon, label, children: visible(children, role) }
      }
      return { key, icon, label: key === '/students' && role === 'COACH' ? '我的学员' : label }
    })
}

export default function AdminLayout() {
  const { user, clear } = useAuthStore()
  const navigate = useNavigate()
  const location = useLocation()
  const isMobile = useIsMobile()
  const [menuOpen, setMenuOpen] = useState(false)
  const loadConfig = useConfigStore((s) => s.load)

  // 预警阈值每次切换页面都重新拉取：超管改了阈值，其它账号翻到下一页就按新阈值计算
  useEffect(() => {
    loadConfig()
  }, [loadConfig, location.pathname])

  // 窗口重新获得焦点时也刷新一次，停在同一页的账号不用刷新页面就能看到新阈值
  useEffect(() => {
    const refresh = () => {
      if (document.visibilityState === 'visible') loadConfig()
    }
    window.addEventListener('focus', refresh)
    document.addEventListener('visibilitychange', refresh)
    return () => {
      window.removeEventListener('focus', refresh)
      document.removeEventListener('visibilitychange', refresh)
    }
  }, [loadConfig])

  const items = useMemo(() => visible(MENU, user?.role ?? ''), [user?.role])

  const selectedKey = location.pathname
  // 系统管理子路由统一高亮；分馆长没有操作日志，直接访问该地址会被路由守卫带回工作台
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
          title={SYSTEM_TITLE}
          onClose={() => setMenuOpen(false)}
          forceRender
          styles={{ body: { padding: 0 } }}
        >
          <Menu {...menuProps} openKeys={drawerOpenKeys} onOpenChange={(keys) => setDrawerOpenKeys(keys)} />
        </Drawer>
      ) : (
        <Sider theme="light" width={200} style={{ borderRight: '1px solid #f0f0f0' }}>
          <div style={{ padding: '20px 16px', fontSize: 16, fontWeight: 700, color: '#1D1D1F', whiteSpace: 'nowrap' }}>
            {SYSTEM_TITLE}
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
            // v1.7.1：页面整体滚动（.fill-viewport 是 min-height），顶栏粘性置顶，长列表滑到页底仍可操作
            position: 'sticky',
            top: 0,
            zIndex: 100,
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
            {/* 站内通知（v1.5.0）：学员请假、新约课、候补补进、有人没能自动签到 */}
            <NotificationBell />
            <Button
              type="text"
              aria-label="修改密码"
              title="修改密码"
              icon={<KeyOutlined />}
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
          <MonthlyBackupReminder />
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}
