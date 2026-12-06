/** 认证与账号管理 API（PRD 附录 A：/auth、/admin/users） */
import { get, post, put } from './request'
import type { Account, LoginResult, Role } from '@/types'

export const authApi = {
  login: (username: string, password: string) =>
    post<LoginResult>('/auth/login', { username, password }),

  logout: () => post<null>('/auth/logout'),

  /** 修改密码（旧密码 + 新密码） */
  changePassword: (oldPassword: string, newPassword: string) =>
    put<null>('/auth/password', { oldPassword, newPassword }),
}

export const accountApi = {
  /** 账号分页列表（超管看全部；分管长看本馆教练/学员） */
  list: (role: Role | '', pageNum: number, pageSize: number, keyword?: string) =>
    get<{ total: number; list: Account[] }>('/admin/users', { role: role || undefined, keyword, pageNum, pageSize }),

  /** 新建账号：超管建分管长；分管长建教练/学员 */
  create: (data: { username: string; realName: string; role: Role; initialPassword: string }) =>
    post<Account>('/admin/users', data),

  /** 启用/停用 */
  setStatus: (userId: number, status: number) => put<Account>(`/admin/users/${userId}`, { status }),

  /** 重置密码（分管长重置教练/学员密码，PRD 3.3） */
  resetPassword: (userId: number, newPassword: string) =>
    put<null>(`/admin/users/${userId}/password`, { newPassword }),
}
