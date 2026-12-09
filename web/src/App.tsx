/** 路由表（PRD 附录 C 前端页面清单） */
import { createBrowserRouter, Navigate, RouterProvider } from 'react-router-dom'
import AdminLayout from '@/layouts/AdminLayout'
import H5Layout from '@/layouts/H5Layout'
import { RequireAuth, RequireStaff, RequireSuper } from '@/router/guard'

import Login from '@/pages/login/Login'
import ChangePassword from '@/pages/login/ChangePassword'
import Dashboard from '@/pages/dashboard/Dashboard'
import MonthRenewals from '@/pages/dashboard/MonthRenewals'
import Students from '@/pages/students/Students'
import Coaches from '@/pages/coaches/Coaches'
import Consume from '@/pages/consume/Consume'
import Records from '@/pages/records/Records'
import Points from '@/pages/points/Points'
import Schedule from '@/pages/schedule/Schedule'
import Reports from '@/pages/reports/Reports'
import Export from '@/pages/export/Export'
import SystemUsers from '@/pages/system/Users'
import SystemDict from '@/pages/system/Dict'
import SystemConfig from '@/pages/system/Config'
import SystemLogs from '@/pages/system/Logs'
import SystemVersions from '@/pages/system/Versions'
import H5Home from '@/pages/h5/Home'
import H5Records from '@/pages/h5/Records'
import H5Renewals from '@/pages/h5/Renewals'
import H5Points from '@/pages/h5/Points'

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
      { path: '/schedule', element: <Schedule /> },
      { path: '/reports', element: <Reports /> },
      { path: '/export', element: <Export /> },
      { path: '/system/users', element: <SystemUsers /> },
      { path: '/system/dict', element: <SystemDict /> },
      { path: '/system/config', element: <SystemConfig /> },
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
    ],
  },

  { path: '*', element: <Navigate to="/" replace /> },
])

export default function App() {
  return <RouterProvider router={router} />
}
