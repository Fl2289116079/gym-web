/** 认证与账号管理 API（PRD 附录 A：/auth、/admin/users） */
import { get, post, put } from './request'
import type { Account, AccountDeleteResult, BranchAdminCreate, LoginResult, Role } from '@/types'

export const authApi = {
  /** 登录：账号 + 密码（教练/分馆长/超管为手机号，学员为姓名） */
  login: (username: string, password: string) =>
    post<LoginResult>('/auth/login', { username, password }),

  logout: () => post<null>('/auth/logout'),

  /** 修改密码（旧密码 + 新密码 + 确认，与后端 ChangePasswordDTO 对齐） */
  changePassword: (oldPassword: string, newPassword: string, confirmPassword: string) =>
    put<null>('/auth/password', { oldPassword, newPassword, confirmPassword }),
}

export const accountApi = {
  /** 账号分页列表（超管看全部；分馆长看本馆教练/学员） */
  list: (role: Role | '', pageNum: number, pageSize: number, keyword?: string) =>
    get<{ total: number; list: Account[] }>('/admin/users', { role: role || undefined, keyword, pageNum, pageSize }),

  /**
   * 超管新建分馆长账号（登录名为手机号，密码留空用默认 123456）。
   * v1.2.0 起教练账号在「教练管理」创建、学员账号随新增学员自动开通，都不走这里。
   */
  create: (data: BranchAdminCreate) =>
    post<{ username: string; initialPassword: string }>('/admin/users', data),

  /** 启用/停用 */
  setStatus: (userId: number, status: number) => put<null>(`/admin/users/${userId}`, { status }),

  /** 重置密码（分馆长重置教练/学员密码，PRD 3.3；学员账号重置后统一为 123） */
  resetPassword: (userId: number, newPassword: string) =>
    post<null>(`/admin/users/${userId}/reset-password`, { targetUserId: userId, newPassword }),

  /**
   * 超管删除账号（v1.4.0，需超管登录密码）：教练账号会释放名下全部学员，学员账号只收回登录。
   * 「停用」功能保留，仍在 setStatus。
   */
  remove: (userId: number, password: string) =>
    post<AccountDeleteResult>(`/admin/users/${userId}/delete`, { password }),
}
