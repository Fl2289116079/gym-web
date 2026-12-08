/**
 * 本地建档文件夹工具（v1.3.0 月度学员数据备份）：
 * - 在支持 File System Access API 的桌面浏览器（HTTPS 或 localhost）下，可让用户选择并记住一个本地文件夹，
 *   备份时直接将全部学员 Excel 写入该文件夹；
 * - 在不支持直写本地文件夹的环境（如 HTTP 公网 IP、Safari、手机浏览器）下，自动回退为浏览器标准文件下载，
 *   并提示用户归档至本地建档文件夹。
 */
import { triggerBrowserDownload } from '@/api/request'

interface DirHandleLike {
  name: string
  queryPermission?: (opts: { mode: 'readwrite' }) => Promise<'granted' | 'denied' | 'prompt'>
  requestPermission?: (opts: { mode: 'readwrite' }) => Promise<'granted' | 'denied' | 'prompt'>
  getFileHandle: (name: string, opts: { create: boolean }) => Promise<{
    createWritable: () => Promise<{
      write: (data: Blob) => Promise<void>
      close: () => Promise<void>
    }>
  }>
}

interface PickerWindow extends Window {
  showDirectoryPicker?: (opts?: { mode?: 'read' | 'readwrite'; id?: string }) => Promise<DirHandleLike>
}

const DB_NAME = 'gym-local-backup-db'
const STORE_NAME = 'handles'
const DIR_KEY = 'student-backup-dir'
export const BACKUP_STATUS_UPDATED_EVENT = 'gym-monthly-backup-updated'

/** 浏览器是否支持选择本地文件夹并直接写入（需 HTTPS 或 localhost） */
export function isDirectoryPickerSupported(): boolean {
  return typeof window !== 'undefined'
    && typeof (window as PickerWindow).showDirectoryPicker === 'function'
    && window.isSecureContext
}

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1)
    req.onupgradeneeded = () => {
      if (!req.result.objectStoreNames.contains(STORE_NAME)) {
        req.result.createObjectStore(STORE_NAME)
      }
    }
    req.onsuccess = () => resolve(req.result)
    req.onerror = () => reject(req.error)
  })
}

/** 读取上次绑定的本地建档文件夹句柄（浏览器重启后仍可保留名称，写入时按需向用户确认授权） */
export async function getSavedBackupDir(): Promise<DirHandleLike | null> {
  if (!isDirectoryPickerSupported() || typeof indexedDB === 'undefined') {
    return null
  }
  try {
    const db = await openDb()
    return await new Promise<DirHandleLike | null>((resolve) => {
      const tx = db.transaction(STORE_NAME, 'readonly')
      const req = tx.objectStore(STORE_NAME).get(DIR_KEY)
      req.onsuccess = () => resolve((req.result as DirHandleLike | undefined) ?? null)
      req.onerror = () => resolve(null)
    })
  } catch {
    return null
  }
}

/** 持久化所选文件夹句柄到 IndexedDB */
async function saveBackupDir(handle: DirHandleLike): Promise<void> {
  try {
    const db = await openDb()
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite')
      tx.objectStore(STORE_NAME).put(handle, DIR_KEY)
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
  } catch {
    /* 存储失败不阻断本次写入 */
  }
}

/** 弹出系统目录选择器绑定本地建档文件夹；用户取消时返回 null */
export async function pickBackupDir(): Promise<DirHandleLike | null> {
  const picker = (window as PickerWindow).showDirectoryPicker
  if (!picker) return null
  try {
    const handle = await picker({ mode: 'readwrite', id: 'gym-student-archive' })
    await saveBackupDir(handle)
    return handle
  } catch (err) {
    // 用户主动取消选择框（AbortError）静默返回 null
    if (err instanceof DOMException && err.name === 'AbortError') {
      return null
    }
    throw err
  }
}

/**
 * 将学员备份 Excel 保存到本地：
 * - 若已绑定本地建档文件夹且获得写入授权，直接写入该文件夹；
 * - 否则回退为浏览器文件下载。
 */
export async function saveBackupFileLocally(
  blob: Blob,
  filename: string,
  dirHandle?: DirHandleLike | null,
): Promise<{ mode: 'folder' | 'download'; folderName: string }> {
  if (dirHandle) {
    let granted = true
    if (dirHandle.queryPermission) {
      const perm = await dirHandle.queryPermission({ mode: 'readwrite' })
      if (perm !== 'granted' && dirHandle.requestPermission) {
        granted = (await dirHandle.requestPermission({ mode: 'readwrite' })) === 'granted'
      } else {
        granted = perm === 'granted'
      }
    }
    if (granted) {
      const fileHandle = await dirHandle.getFileHandle(filename, { create: true })
      const writable = await fileHandle.createWritable()
      await writable.write(blob)
      await writable.close()
      return { mode: 'folder', folderName: dirHandle.name }
    }
  }
  triggerBrowserDownload(blob, filename)
  return { mode: 'download', folderName: '' }
}

/** 通知布局顶部提醒条与导出页同步刷新本月备份状态 */
export function notifyBackupStatusUpdated(): void {
  window.dispatchEvent(new CustomEvent(BACKUP_STATUS_UPDATED_EVENT))
}
