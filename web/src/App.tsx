/** 路由表（PRD 附录 C 前端页面清单） */
import { createBrowserRouter, Navigate } from 'react-router-dom'
import { RouterProvider } from 'react-router-dom'
import AdminLayout from '@/layouts/AdminLayout'
import H5Layout from '@/layouts/H5Layout'
import { RequireAuth, RequireStaff } from '@/router/guard'

import Login from '@/pages/login/Login'
import ChangePassword from '@/pages/login/ChangePassword'
import Dashboard from '@/pages/dashboard/Dashboard'
import Students from '@/pages/students/Students'
import Coaches from '@/pages/coaches/Coaches'
import Consume from '@/pages/consume/Consume'
import ScanSession from '@/pages/consume/ScanSession'
import Records from '@/pages/records/Records'
import Reports from '@/pages/reports/Reports'
import Export from '@/pages/export/Export'
import SystemUsers from '@/pages/system/Users'
import SystemDict from '@/pages/system/Dict'
import SystemConfig from '@/pages/system/Config'
import SystemLogs from '@/pages/system/Logs'
import H5Home from '@/pages/h5/Home'
import H5Records from '@/pages/h5/Records'
import H5Renewals from '@/pages/h5/Renewals'
import H5Points from '@/pages/h5/Points'
import H5Checkin from '@/pages/h5/Checkin'

const router = createBrowserRouter([
  { path: '/login', element: <Login /> },
  { path: '/password', element: <ChangePassword /> },

  // 管理端（超管/分管长/教练）
  {
    element: (
      <RequireStaff>
        <AdminLayout />
      </RequireStaff>
    ),
    children: [
      { path: '/', element: <Dashboard /> },
      { path: '/students', element: <Students /> },
      { path: '/coaches', element: <Coaches /> },
      { path: '/consume', element: <Consume /> },
      { path: '/consume/scan', element: <ScanSession /> },
      { path: '/records', element: <Records /> },
      { path: '/reports', element: <Reports /> },
      { path: '/export', element: <Export /> },
      { path: '/system/users', element: <SystemUsers /> },
      { path: '/system/dict', element: <SystemDict /> },
      { path: '/system/config', element: <SystemConfig /> },
      { path: '/system/logs', element: <SystemLogs /> },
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
      { path: '/h5/checkin/:token', element: <H5Checkin /> },
    ],
  },

  { path: '*', element: <Navigate to="/" replace /> },
])

export default function App() {
  return <RouterProvider router={router} />
}
