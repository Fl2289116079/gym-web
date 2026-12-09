/** 登录态（Zustand + localStorage 持久化，PRD 6.4：7 天免重复登录） */
import { create } from 'zustand'
import { persist } from 'zustand/middleware'
import type { LoginUser } from '@/types'

interface AuthState {
  token: string | null
  user: LoginUser | null
  setAuth: (token: string, user: LoginUser) => void
  clear: () => void
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      token: null,
      user: null,
      setAuth: (token, user) => set({ token, user }),
      clear: () => set({ token: null, user: null }),
    }),
    { name: 'gym-auth' },
  ),
)

/** 是否管理端角色（超管/分馆长/教练） */
export const isStaff = (user: LoginUser | null): boolean =>
  user !== null && user.role !== 'STUDENT'
