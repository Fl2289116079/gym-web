/** 路由守卫（PRD 附录 C：导航菜单按角色生成；权限以服务端校验为准） */
import { Navigate, useLocation } from 'react-router-dom'
import type { ReactNode } from 'react'
import { useAuthStore } from '@/stores/auth'

/** 需要登录 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { token, user } = useAuthStore()
  const location = useLocation()
  if (!token || !user) {
    return <Navigate to="/login" state={{ from: location.pathname }} replace />
  }
  // 学员只能停留在 /h5 分区
  if (user.role === 'STUDENT' && !location.pathname.startsWith('/h5')) {
    return <Navigate to="/h5/home" replace />
  }
  return <>{children}</>
}

/** 仅管理端角色可访问的页面（看板/学员/导出等） */
export function RequireStaff({ children }: { children: ReactNode }) {
  const { user } = useAuthStore()
  if (!user || user.role === 'STUDENT') {
    return <Navigate to="/login" replace />
  }
  return <>{children}</>
}

/** 仅超级管理员可访问的页面（操作日志，v1.2.0 起分馆长不再可见） */
export function RequireSuper({ children }: { children: ReactNode }) {
  const { user } = useAuthStore()
  if (!user || user.role !== 'SUPER_ADMIN') {
    return <Navigate to="/" replace />
  }
  return <>{children}</>
}
