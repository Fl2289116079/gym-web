/** axios 统一封装 —— 规范见 docs/PRD.md 6.4 与 AGENTS.md 4.2 */
import axios from 'axios'
import { message } from 'antd'
import type { ApiResp } from '@/types'
import { useAuthStore } from '@/stores/auth'

const request = axios.create({
  baseURL: '/api/v1',
  timeout: 30_000,
})

// 请求拦截：注入 satoken Header（PRD 6.4 认证约定）
request.interceptors.request.use((config) => {
  const token = useAuthStore.getState().token
  if (token) {
    config.headers['satoken'] = token
  }
  return config
})

/** 会话过期统一处理：后端 401 以 HTTP 200 + body code 401 返回（全局异常处理器），两个分支都要清态并跳登录页 */
function forceLogout(): void {
  useAuthStore.getState().clear()
  message.warning('登录已过期，请重新登录')
  window.location.href = '/login'
}

// 响应拦截：统一解包 + 错误处理
request.interceptors.response.use(
  async (response) => {
    // 文件流导出（blob）直接放行；但后端业务错误是 HTTP 200 + JSON，下载接口出错时 blob 里装的是错误体，
    // 不拦下来就会存成一个打不开的「xlsx」——还原成统一的错误提示
    if (response.config.responseType === 'blob') {
      if (!(response.data instanceof Blob) || !response.data.type.includes('application/json')) return response
      response.data = JSON.parse(await response.data.text()) as ApiResp<unknown>
    }
    const resp = response.data as ApiResp<unknown>
    if (resp.code === 401) {
      forceLogout()
      return Promise.reject(new ApiError(401, resp.msg))
    }
    if (resp.code !== 0) {
      // 业务错误也是 HTTP 200 + body code 返回，这条成功分支同样要提示（各页面的 catch 都依赖这里）
      message.error(resp.msg || '操作失败')
      return Promise.reject(new ApiError(resp.code, resp.msg))
    }
    // 返回改造：将响应体替换为解包后的结构，供 get/post 泛型读取
    response.data = resp
    return response
  },
  async (error) => {
    // 后端约定的业务/系统错误体（下载请求的非 2xx 错误体是 blob，先还原成 JSON）
    let resp = error.response?.data as ApiResp<unknown> | undefined
    if (resp instanceof Blob && resp.type.includes('application/json')) {
      resp = JSON.parse(await resp.text()) as ApiResp<unknown>
    }
    if (resp) {
      if (resp.code === 401) {
        forceLogout()
        return Promise.reject(new ApiError(401, resp.msg))
      }
      // 4xx 业务错误：msg 可直接展示给用户（PRD 6.4）
      message.error(resp.msg || '操作失败')
      return Promise.reject(new ApiError(resp.code, resp.msg))
    }
    message.error('网络异常或服务不可用，请稍后重试')
    return Promise.reject(new ApiError(-1, 'network error'))
  },
)

/** 业务错误对象 */
export class ApiError extends Error {
  constructor(public code: number, msg: string) {
    super(msg)
  }
}

/** 泛型 GET/POST/PUT/DELETE 快捷方法：返回解包后的 data */
export async function get<T>(url: string, params?: Record<string, unknown>): Promise<T> {
  const resp = await request.get<ApiResp<T>>(url, { params })
  return resp.data.data
}

export async function post<T>(url: string, body?: unknown): Promise<T> {
  const resp = await request.post<ApiResp<T>>(url, body)
  return resp.data.data
}

export async function put<T>(url: string, body?: unknown, params?: Record<string, unknown>): Promise<T> {
  const resp = await request.put<ApiResp<T>>(url, body, { params })
  return resp.data.data
}

export async function del<T>(url: string, params?: Record<string, unknown>): Promise<T> {
  const resp = await request.delete<ApiResp<T>>(url, { params })
  return resp.data.data
}

/** 获取文件流（blob + 服务端下发文件名），供导出下载或写入本地文件夹共用 */
export async function fetchBlob(
  url: string,
  params: Record<string, unknown> | undefined,
  fallbackName: string,
): Promise<{ blob: Blob; filename: string }> {
  const resp = await request.get(url, { params, responseType: 'blob' })
  const blob = new Blob([resp.data])
  const disposition = (resp.headers['content-disposition'] as string | undefined) ?? ''
  const match = disposition.match(/filename\*?=(?:UTF-8''|")?([^";]+)/i)
  const filename = match?.[1] ? decodeURIComponent(match[1]) : fallbackName
  return { blob, filename }
}

/** 触发浏览器直接保存文件到本地下载目录 */
export function triggerBrowserDownload(blob: Blob, filename: string): void {
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = filename
  document.body.appendChild(a)
  a.click()
  URL.revokeObjectURL(a.href)
  a.remove()
}

/** 文件下载：blob 响应 + Content-Disposition 文件名兜底 */
export async function download(url: string, params: Record<string, unknown> | undefined, fallbackName: string): Promise<void> {
  const { blob, filename } = await fetchBlob(url, params, fallbackName)
  triggerBrowserDownload(blob, filename)
}

export default request
