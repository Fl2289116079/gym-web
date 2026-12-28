/** 管理端布局：侧边菜单按角色生成（PRD 附录 C 菜单规则）。
 *  v2.1.0（PRD V2.9）：按登录设备动态分流 UI——触屏设备（手机/平板）为移动端形态：
 *  底部 TabBar（四高频入口 + 「更多」面板）；电脑为桌面形态：侧边栏（不再按窗口宽窄切换抽屉）。
 *  同一账号功能与数据完全一致，只有交互形态不同 */
import { useEffect, useMemo } from 'react'
import { Button, Dropdown, Layout, Menu, Space } from 'antd'
import {
  DashboardOutlined, TeamOutlined, UserOutlined, CheckSquareOutlined,
  FileSearchOutlined, ExportOutlined, SettingOutlined, LineChartOutlined,
  LogoutOutlined, KeyOutlined, CalendarOutlined, GiftOutlined,
  SunOutlined, MoonOutlined, BookOutlined, ControlOutlined, BankOutlined, HistoryOutlined,
  FireOutlined, FlagOutlined, ThunderboltOutlined,
} from '@ant-design/icons'
import { Outlet, useNavigate, useLocation } from 'react-router-dom'
import { useAuthStore } from '@/stores/auth'
import { useConfigStore } from '@/stores/config'
import { useActivityStore } from '@/stores/activity'
import { useThemeStore, type ThemeMode } from '@/stores/theme'
import { chipColor } from '@/utils/theme'
import { authApi } from '@/api/auth'
import { ROLE_LABEL } from '@/types'
import { useIsTouchDevice } from '@/utils/device'
import MobileTabBar, { TABBAR_OFFSET, type MobileMenuItem } from '@/components/MobileTabBar'
import BrandLogo from '@/components/BrandLogo'
import MonthlyBackupReminder from '@/components/MonthlyBackupReminder'
import NotificationBell from '@/components/NotificationBell'
import FestivalEgg from '@/components/FestivalEgg'

const { Sider, Header, Content } = Layout

/** 界面名称（PRD 4.1 规则 7）：登录页、浏览器标签页、左侧导航顶部三处同名 */
export const SYSTEM_TITLE = '教务统一管理系统'

const ALL_STAFF = ['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH']
const MANAGERS = ['SUPER_ADMIN', 'BRANCH_ADMIN']

type MenuDef = { key: string; icon?: React.ReactNode; label: string; roles: string[]; children?: MenuDef[] }
/** 交给 Menu 的项：已按角色过滤，不带 roles */
type MenuItem = { key: string; icon?: React.ReactNode; label: string; children?: MenuItem[] }

/** v2.0.0 视觉（PRD 5.1）：每个菜单项配一枚柔和彩色图标徽章（浅底深字，Emaily 风）。
 *  浅色底是模块级常量；实际底色按深浅模式经 chipColor 转换（深色=主色半透明底），
 *  所以徽章在组件内按 mode 组装（ITEMS_WITH_CHIPS），不能在模块级把样式钉死 */
const CHIP_COLORS: Record<string, { fg: string; bg: string }> = {
  '/': { fg: '#4F6BED', bg: '#EAEFFE' },          // 工作台：蓝
  '/students': { fg: '#22A05E', bg: '#E4F6EC' },  // 学员：绿
  '/consume': { fg: '#8A5CF6', bg: '#F0EBFF' },   // 消课签到：紫
  '/records': { fg: '#1FA8CC', bg: '#E4F6FA' },   // 消课记录：青
  '/schedule': { fg: '#F08A1D', bg: '#FEF1E0' },  // 排课：橙
  '/points': { fg: '#E8559C', bg: '#FDEAF4' },    // 积分：粉
  '/teaching': { fg: '#B7791F', bg: '#FBF3DE' },  // 教学演示：芥末金（v2.4.0）
  '/coaches': { fg: '#0FA98D', bg: '#E2F6F1' },   // 教练：青绿
  '/reports': { fg: '#6172F3', bg: '#EBEEFE' },   // 报表：靛蓝
  '/export': { fg: '#2E90FA', bg: '#E6F1FE' },    // 导出：亮蓝
  '/system': { fg: '#64748B', bg: '#EEF1F6' },    // 系统：石板灰
  // 「更多」宫格里的系统子项（v2.1.1）：子项原本共用兜底灰底，配专属色后一眼区分
  '/system/users': { fg: '#2E90FA', bg: '#E6F1FE' },    // 账号：亮蓝
  '/system/dict': { fg: '#1FA8CC', bg: '#E4F6FA' },     // 字典：青
  '/system/config': { fg: '#F08A1D', bg: '#FEF1E0' },   // 阈值：橙
  '/system/branches': { fg: '#8A5CF6', bg: '#F0EBFF' }, // 分馆：紫
  '/system/logs': { fg: '#E8559C', bg: '#FDEAF4' },     // 日志：粉
  '/system/versions': { fg: '#6172F3', bg: '#EBEEFE' }, // 版本：靛蓝
  // 篝火晚会活动（v2.3.1）与其配置项
  '/activity': { fg: '#E8590C', bg: '#FFEDE0' },         // 活动：火橙
  '/activity/bonfire': { fg: '#E8590C', bg: '#FFEDE0' }, // 篝火晚会：火橙
  '/system/activity': { fg: '#E8590C', bg: '#FFEDE0' },  // 活动配置：火橙
}

function chipIcon(key: string, icon: React.ReactNode, mode: ThemeMode) {
  const c = chipColor(mode, CHIP_COLORS[key] ?? { fg: '#4F6BED', bg: '#EAEFFE' })
  return (
    <span className="menu-chip" style={{ background: c.bg, color: c.fg }}>
      {icon}
    </span>
  )
}

/** 给按角色过滤后的菜单递归套上彩色徽章（切深浅色时整个 items 会重算） */
function withChips(items: MenuItem[], mode: ThemeMode): MenuItem[] {
  return items.map(({ key, icon, label, children }) => ({
    key,
    label,
    icon: icon ? chipIcon(key, icon, mode) : undefined,
    children: children ? withChips(children, mode) : undefined,
  }))
}

/** 菜单项原始定义（不带徽章样式）：教练=工作台/我的学员/消课签到/记录/排课/积分；分馆长与超管另有管理项（PRD 附录 C） */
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
  // 教学演示（v2.4.0，PRD 4.18）：全员工角色可用的 3D 人模教学工具
  { key: '/teaching', icon: <ThunderboltOutlined />, label: '教学演示', roles: ALL_STAFF },
  { key: '/coaches', icon: <UserOutlined />, label: '教练管理', roles: MANAGERS },
  { key: '/reports', icon: <LineChartOutlined />, label: '汇总报表', roles: MANAGERS },
  { key: '/export', icon: <ExportOutlined />, label: '数据导出', roles: MANAGERS },
  {
    key: '/system', icon: <SettingOutlined />, label: '系统管理', roles: MANAGERS, children: [
      { key: '/system/users', label: '账号管理', roles: MANAGERS },
      { key: '/system/dict', label: '字典管理', roles: MANAGERS },
      { key: '/system/config', label: '阈值配置', roles: MANAGERS },
      // 分馆管理、活动配置、操作日志与更新日志/回档仅超管可见（服务端同步限定）
      { key: '/system/branches', label: '分馆管理', roles: ['SUPER_ADMIN'] },
      { key: '/system/activity', label: '活动配置', roles: ['SUPER_ADMIN'] },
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

/** 菜单树：静态业务项 + 按后端配置动态出现的「活动 → 篝火晚会」二级菜单（v2.3.2 起）。
 *  可见性以服务端配置为准（开关开且角色在开放名单里，useActivityStore 已拉好），这里只负责插入位置：
 *  「活动」固定排在「教学演示」（v2.4.0，积分之后）之后 */
function menuDefs(activityVisible: boolean): MenuDef[] {
  const defs = [...MENU]
  if (activityVisible) {
    const after = defs.findIndex((d) => d.key === '/teaching')
    defs.splice(after >= 0 ? after + 1 : 6, 0, {
      key: '/activity',
      icon: <FireOutlined />,
      label: '活动',
      roles: ALL_STAFF,
      children: [{ key: '/activity/bonfire', label: '篝火晚会', roles: ALL_STAFF }],
    })
  }
  return defs
}

export default function AdminLayout() {
  const { user, clear } = useAuthStore()
  const navigate = useNavigate()
  const location = useLocation()
  // 设备分流总开关（PRD V2.9）：触屏设备 = 移动端形态（底部 TabBar），电脑 = 桌面形态（侧边栏）
  const isTouch = useIsTouchDevice()
  // 深浅色（v2.0.0，PRD 5.1）：mode 同时驱动徽章配色与顶栏/侧栏的内联色
  const mode = useThemeStore((s) => s.mode)
  const toggleTheme = useThemeStore((s) => s.toggle)
  const dark = mode === 'dark'
  const loadConfig = useConfigStore((s) => s.load)
  const loadActivity = useActivityStore((s) => s.load)
  const activityVisible = useActivityStore((s) => s.visible)

  // 预警阈值每次切换页面都重新拉取：超管改了阈值，其它账号翻到下一页就按新阈值计算。
  // 活动可见性同节奏刷新（v2.3.1）：超管开/关活动，其它账号切页即见
  useEffect(() => {
    loadConfig()
    loadActivity()
  }, [loadConfig, loadActivity, location.pathname])

  // 窗口重新获得焦点时也刷新一次，停在同一页的账号不用刷新页面就能看到新阈值
  useEffect(() => {
    const refresh = () => {
      if (document.visibilityState === 'visible') {
        loadConfig()
        loadActivity()
      }
    }
    window.addEventListener('focus', refresh)
    document.addEventListener('visibilitychange', refresh)
    return () => {
      window.removeEventListener('focus', refresh)
      document.removeEventListener('visibilitychange', refresh)
    }
  }, [loadConfig, loadActivity])

  // 徽章底色按深浅模式转换，所以 items 依赖里带 mode（切色时整棵菜单重算）
  const defs = useMemo(() => menuDefs(activityVisible), [activityVisible])
  const items = useMemo(() => withChips(visible(defs, user?.role ?? ''), mode), [defs, user?.role, mode])

  // 触屏设备的 TabBar 菜单：与桌面菜单同源按角色过滤，扁平化（「系统管理」子项展开进「更多」面板）。
  // 子项原本没有专属图标，这里按 key 配「系统管理」分区专属图标，配色复用菜单徽章色板，
  // 「更多」宫格里的图标才能和桌面侧边栏一样一眼区分
  const touchItems = useMemo<MobileMenuItem[]>(() => {
    const systemChildIcons: Record<string, React.ReactNode> = {
      '/system/users': <UserOutlined />,
      '/system/dict': <BookOutlined />,
      '/system/config': <ControlOutlined />,
      '/system/branches': <BankOutlined />,
      '/system/logs': <FileSearchOutlined />,
      '/system/versions': <HistoryOutlined />,
      '/system/activity': <FlagOutlined />,
      // 「活动 → 篝火晚会」二级项在「更多」宫格里的图标（子项本身不带 icon，按 key 补）
      '/activity/bonfire': <FireOutlined />,
    }
    return visible(defs, user?.role ?? '').flatMap((i) =>
      (i.children ?? [i]).map((c) => {
        const chip = chipColor(mode, CHIP_COLORS[c.key] ?? CHIP_COLORS['/system'])
        return {
          key: c.key,
          label: c.label,
          icon: c.icon ?? systemChildIcons[c.key] ?? <SettingOutlined />,
          chipFg: chip.fg,
          chipBg: chip.bg,
        }
      }),
    )
  }, [defs, user?.role, mode])

  const selectedKey = location.pathname
  // 系统管理 / 活动的子路由统一高亮并展开父级；分馆长没有操作日志，直接访问该地址会被路由守卫带回工作台
  const openKeys = location.pathname.startsWith('/system')
    ? ['/system']
    : location.pathname.startsWith('/activity')
      ? ['/activity']
      : []

  const handleLogout = async () => {
    try {
      await authApi.logout()
    } finally {
      clear()
      navigate('/login', { replace: true })
    }
  }

  const goTo = (key: string) => {
    navigate(key)
  }

  const menuProps = {
    mode: 'inline' as const,
    selectedKeys: [selectedKey],
    items,
    onClick: ({ key }: { key: string }) => goTo(key),
  }

  return (
    // content-bg：柔和色斑挂在根元素上（内层 Layout/Content 透明）。v2.3.3 起整页锁定一屏高：
    // 侧边菜单与顶栏常驻可见，只有右侧内容区自己出滚动条——此前整页随窗口滚，
    // 内容一长（如更新日志）当前菜单项就被顶出屏幕外
    <Layout className="fill-viewport content-bg" style={{ height: '100dvh', minHeight: 0, overflow: 'hidden' }}>
      {/* 桌面形态（电脑，含窄窗口）：侧边栏常驻，不再按窗口宽窄切换抽屉（PRD V2.9）。
          触屏设备不渲染侧边栏，导航全在底部 TabBar。
          侧边栏自身限高：品牌标固定，菜单超出时侧边栏内出滚动条（菜单项始终够得着） */}
      {!isTouch && (
        <Sider
          theme="light"
          width={208}
          className="admin-sider"
          style={{
            display: 'flex',
            flexDirection: 'column',
            borderRight: dark ? '1px solid #262A38' : '1px solid #EEF0F6',
            background: dark ? '#161821' : '#FBFCFF',
          }}
        >
          {/* 品牌标：蓝紫渐变圆角块 + 系统名（v2.0.0 视觉，PRD 5.1） */}
          <div style={{ padding: '18px 16px 12px', display: 'flex', alignItems: 'center', gap: 10, flexShrink: 0 }}>
            <span className="logo-chip"><BrandLogo size={32} /></span>
            <span style={{ fontSize: 16, fontWeight: 700, color: dark ? '#E8EAF2' : '#26262E', whiteSpace: 'nowrap' }}>
              {SYSTEM_TITLE}
            </span>
          </div>
          <Menu {...menuProps} className="admin-scroll" style={{ background: 'transparent', flex: 1, minHeight: 0, overflowY: 'auto', overflowX: 'hidden' }} defaultOpenKeys={openKeys} />
        </Sider>
      )}
      <Layout style={{ background: 'transparent', height: '100%', minHeight: 0, overflow: 'hidden' }}>
        <Header
          style={{
            // 半透明 + 毛玻璃：页面从顶栏下滑过时有通透感（v2.0.0 视觉）。
            // v2.3.3 起内容区自己滚动，顶栏天然常驻，粘性定位不再必要但保留无害
            background: dark ? 'rgba(22, 24, 33, 0.78)' : 'rgba(255, 255, 255, 0.82)',
            backdropFilter: 'blur(8px)',
            borderBottom: dark ? '1px solid #262A38' : '1px solid #EEF0F6',
            display: 'flex',
            justifyContent: isTouch ? 'space-between' : 'flex-end',
            alignItems: 'center',
            padding: isTouch ? '0 8px 0 12px' : '0 24px',
            height: isTouch ? 56 : undefined,
            lineHeight: isTouch ? '56px' : undefined,
            flexShrink: 0,
            zIndex: 100,
          }}
        >
          {isTouch && (
            // 触屏设备顶栏左侧放品牌标，替代桌面侧边栏顶部的系统名
            <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
              <span className="logo-chip"><BrandLogo size={32} /></span>
              <span style={{ fontSize: 15, fontWeight: 700, color: dark ? '#E8EAF2' : '#26262E', whiteSpace: 'nowrap' }}>
                {SYSTEM_TITLE}
              </span>
            </div>
          )}
          <Space>
            {/* 深浅色切换（v2.0.0，PRD 5.1）：偏好存本机 localStorage，不跟账号走 */}
            <Button
              type="text"
              aria-label="切换深浅色"
              title={dark ? '切换为浅色' : '切换为深色'}
              icon={dark ? <SunOutlined /> : <MoonOutlined />}
              onClick={toggleTheme}
            />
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
              {/* 触屏设备顶栏只留图标（姓名与角色在菜单里看全名），375px 宽下四个控件才放得下 */}
              <Button type="text" aria-label={user?.realName} title={`${ROLE_LABEL[user?.role ?? 'STUDENT']} · ${user?.realName ?? ''}`}>
                <Space size={isTouch ? 0 : 8}>
                  <UserOutlined />
                  {!isTouch && user?.realName}
                </Space>
              </Button>
            </Dropdown>
          </Space>
        </Header>
        {/* 背景透明：露出根元素 content-bg 的柔和色斑（v2.0.0 视觉）。
            触屏设备底部预留 TabBar 高度 + 安全区，长列表不被导航条盖住。
            v2.3.3：唯一滚动容器——超出部分在这里出滚动条，屏幕外没有整页滚动 */}
        <Content
          className="admin-scroll"
          style={{
            padding: isTouch ? 12 : 20,
            paddingBottom: isTouch ? TABBAR_OFFSET : undefined,
            background: 'transparent',
            overflow: 'auto',
            flex: '1 1 0%',
            minHeight: 0,
          }}
        >
          <MonthlyBackupReminder />
          {/* 节日彩蛋（PRD 4.16）：fixed 装饰层，不占布局流 */}
          <FestivalEgg />
          <Outlet />
        </Content>
      </Layout>
      {isTouch && <MobileTabBar items={touchItems} />}
    </Layout>
  )
}
