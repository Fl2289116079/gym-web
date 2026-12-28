/** 路由表（PRD 附录 C 前端页面清单） */
import { lazy, Suspense } from 'react'
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router-dom'
import { Spin } from 'antd'
import AdminLayout from '@/layouts/AdminLayout'
import H5Layout from '@/layouts/H5Layout'
import { RequireAuth, RequireStaff, RequireSuper } from '@/router/guard'

import Login from '@/pages/login/Login'
import ChangePassword from '@/pages/login/ChangePassword'
import Bonfire from '@/pages/activity/Bonfire'
import Dashboard from '@/pages/dashboard/Dashboard'
import MonthRenewals from '@/pages/dashboard/MonthRenewals'
import Students from '@/pages/students/Students'
import Coaches from '@/pages/coaches/Coaches'
import Consume from '@/pages/consume/Consume'
import Records from '@/pages/records/Records'
import Points from '@/pages/points/Points'
import Schedule from '@/pages/schedule/Schedule'
import ClassDetail from '@/pages/schedule/ClassDetail'
import Reports from '@/pages/reports/Reports'
import Export from '@/pages/export/Export'
import SystemUsers from '@/pages/system/Users'
import SystemDict from '@/pages/system/Dict'
import SystemConfig from '@/pages/system/Config'
import SystemActivity from '@/pages/system/ActivityConfig'
import SystemLogs from '@/pages/system/Logs'
import SystemVersions from '@/pages/system/Versions'
import SystemBranches from '@/pages/system/Branches'
import H5Home from '@/pages/h5/Home'
import H5Records from '@/pages/h5/Records'
import H5Renewals from '@/pages/h5/Renewals'
import H5Points from '@/pages/h5/Points'
import H5Booking from '@/pages/h5/Booking'

// 教学演示（FR-20，v2.4.0）：全项目首个懒加载页——three.js 体量大，只让它进本页异步
// chunk，不进主包；其余页面首屏不受影响
const TeachingDemo = lazy(() => import('@/pages/teaching/TeachingDemo'))

function LazyPage({ children }: { children: React.ReactNode }) {
  return (
    <Suspense fallback={<div style={{ display: 'flex', justifyContent: 'center', padding: 120 }}><Spin /></div>}>
      {children}
    </Suspense>
  )
}

const router = createBrowserRouter([
  { path: '/login', element: <Login /> },
  { path: '/password', element: <ChangePassword /> },

  // 管理端（超管/分馆长/教练）。课堂签到 /consume/scan 与 H5 签到页已于 v1.2.0 下线
  {
    element: (
      <RequireStaff>
        <AdminLayout />
      </RequireStaff>
    ),
    children: [
      { path: '/', element: <Dashboard /> },
      { path: '/dashboard/renewals', element: <MonthRenewals /> },
      { path: '/students', element: <Students /> },
      { path: '/coaches', element: <Coaches /> },
      { path: '/consume', element: <Consume /> },
      { path: '/records', element: <Records /> },
      { path: '/points', element: <Points /> },
      // 教学演示（v2.4.0，PRD 4.18）：3D 人模摆姿势教学工具，懒加载
      { path: '/teaching', element: <LazyPage><TeachingDemo /></LazyPage> },
      // 篝火晚会活动页（v2.3.2，PRD 4.17）：布局内整幅场景卡，右上角「全屏」按钮进入全屏沉浸。
      // 菜单是「活动 → 篝火晚会」二级项，入口是否出现由服务端活动配置决定（AdminLayout）
      { path: '/activity/bonfire', element: <Bonfire /> },
      { path: '/schedule', element: <Schedule /> },
      // 课程详情（v1.5.0）：教练工作台今日课程、课表格子点进来
      { path: '/schedule/class/:classId', element: <ClassDetail /> },
      { path: '/reports', element: <Reports /> },
      { path: '/export', element: <Export /> },
      { path: '/system/users', element: <SystemUsers /> },
      { path: '/system/dict', element: <SystemDict /> },
      { path: '/system/config', element: <SystemConfig /> },
      {
        path: '/system/activity',
        element: (
          <RequireSuper>
            <SystemActivity />
          </RequireSuper>
        ),
      },
      {
        path: '/system/logs',
        element: (
          <RequireSuper>
            <SystemLogs />
          </RequireSuper>
        ),
      },
      {
        path: '/system/versions',
        element: (
          <RequireSuper>
            <SystemVersions />
          </RequireSuper>
        ),
      },
      {
        path: '/system/branches',
        element: (
          <RequireSuper>
            <SystemBranches />
          </RequireSuper>
        ),
      },
    ],
  },

  // 学员端 H5（学员角色专属分区，手机竖屏优先）
  {
    path: '/h5',
    element: (
      <RequireAuth>
        <H5Layout />
      </RequireAuth>
    ),
    children: [
      { path: '/h5/home', element: <H5Home /> },
      { path: '/h5/records', element: <H5Records /> },
      { path: '/h5/renewals', element: <H5Renewals /> },
      { path: '/h5/points', element: <H5Points /> },
      { path: '/h5/booking', element: <H5Booking /> },
      // 篝火晚会活动页（学员端，v2.3.2）：同样为布局内场景卡 + 右上角全屏
      { path: '/h5/bonfire', element: <Bonfire /> },
    ],
  },

  { path: '*', element: <Navigate to="/" replace /> },
])

export default function App() {
  return <RouterProvider router={router} />
}
