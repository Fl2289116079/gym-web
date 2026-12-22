/**
 * 月度学员数据自动备份提醒（v1.3.0）：
 * - 每自然月首次进入管理端（分馆长 / 超管）且本月尚未确认备份时，显示顶部提醒条并弹窗提示手动确认；
 * - 仅备份全部在册学员数据（Excel）；
 * - 桌面 HTTPS/localhost 环境支持绑定本地建档文件夹直接写入，其余环境自动走浏览器下载，随后回写本月确认记录。
 */
import { modalWidth } from '@/utils/responsive'
import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Modal, Space, Tag, Typography, message, theme as antdTheme } from 'antd'
import { FolderOpenOutlined, SafetyCertificateOutlined } from '@ant-design/icons'
import { backupApi } from '@/api/system'
import { useAuthStore } from '@/stores/auth'
import {
  BACKUP_STATUS_UPDATED_EVENT,
  getSavedBackupDir,
  isDirectoryPickerSupported,
  notifyBackupStatusUpdated,
  pickBackupDir,
  saveBackupFileLocally,
} from '@/utils/localBackup'
import type { MonthlyBackupStatus } from '@/types'

const { Text } = Typography

export default function MonthlyBackupReminder() {
  const { token } = antdTheme.useToken()
  const role = useAuthStore((s) => s.user?.role)
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'

  const [status, setStatus] = useState<MonthlyBackupStatus | null>(null)
  const [modalOpen, setModalOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [dirName, setDirName] = useState<string>('')
  const pickerSupported = isDirectoryPickerSupported()

  const loadStatus = useCallback(async (allowPopup: boolean) => {
    if (!manager) return
    try {
      const s = await backupApi.monthlyStatus()
      setStatus(s)
      if (!s.backedUpThisMonth && allowPopup) {
        const key = `gym-monthly-backup-prompted-${s.currentMonth}`
        if (!sessionStorage.getItem(key)) {
          sessionStorage.setItem(key, '1')
          setModalOpen(true)
        }
      }
    } catch {
      /* 静默，避免打断正常业务 */
    }
  }, [manager])

  useEffect(() => {
    if (!manager) return
    loadStatus(true)
    if (pickerSupported) {
      getSavedBackupDir().then((h) => setDirName(h?.name ?? '')).catch(() => undefined)
    }
  }, [manager, loadStatus, pickerSupported])

  useEffect(() => {
    if (!manager) return
    const onUpdated = () => {
      loadStatus(false)
      if (pickerSupported) {
        getSavedBackupDir().then((h) => setDirName(h?.name ?? '')).catch(() => undefined)
      }
    }
    window.addEventListener(BACKUP_STATUS_UPDATED_EVENT, onUpdated)
    return () => window.removeEventListener(BACKUP_STATUS_UPDATED_EVENT, onUpdated)
  }, [manager, loadStatus, pickerSupported])

  if (!manager || !status || status.backedUpThisMonth) {
    return null
  }

  const handleChooseDir = async () => {
    try {
      const handle = await pickBackupDir()
      if (handle) {
        setDirName(handle.name)
        message.success(`已选择本地建档文件夹：${handle.name}`)
      }
    } catch {
      message.error('选择本地文件夹失败，可直接使用浏览器下载备份')
    }
  }

  const handleConfirmBackup = async () => {
    setBusy(true)
    try {
      let handle = pickerSupported ? await getSavedBackupDir() : null
      // 若浏览器支持本地目录选择且尚未绑定目录，允许用户先选一次（取消则走浏览器下载）
      if (pickerSupported && !handle) {
        try {
          handle = await pickBackupDir()
          if (handle) setDirName(handle.name)
        } catch {
          handle = null
        }
      }
      const { blob, filename } = await backupApi.monthlyFile()
      const saved = await saveBackupFileLocally(blob, filename, handle)
      const updated = await backupApi.confirmMonthly(filename, saved.folderName)
      setStatus(updated)
      setModalOpen(false)
      notifyBackupStatusUpdated()
      message.success(
        saved.mode === 'folder'
          ? `本月学员数据已备份至本地文件夹「${saved.folderName}」：${filename}`
          : `本月学员数据已下载（${filename}），请归档至本地建档文件夹`,
      )
    } catch {
      /* 拦截器或浏览器报错已提示 */
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <Alert
        type="warning"
        showIcon
        style={{ marginBottom: 16 }}
        message={
          <Space wrap size={8} align="center">
            <span>
              本月（{status.currentMonth}）学员数据尚未执行本地备份（当前在册 {status.studentCount} 名学员，仅备份学员数据）。
            </span>
            <Button type="primary" size="small" onClick={() => setModalOpen(true)}>
              立即确认备份
            </Button>
          </Space>
        }
      />

      <Modal
        open={modalOpen}
        title={
          <Space>
            <SafetyCertificateOutlined style={{ color: '#FA8C16' }} />
            <span>月度学员数据备份提醒（{status.currentMonth}）</span>
          </Space>
        }
        onCancel={() => setModalOpen(false)}
        footer={[
          <Button key="later" onClick={() => setModalOpen(false)} disabled={busy}>
            稍后提醒
          </Button>,
          <Button key="confirm" type="primary" loading={busy} onClick={handleConfirmBackup}>
            确认并立即备份
          </Button>,
        ]}
        width={modalWidth(500)}
      >
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Text>
            系统每月自动提醒一次备份。本次仅备份全部在册学员数据（当前共 <Text strong>{status.studentCount}</Text> 名，含课时、卡类型、到期时间、积分与所属教练），生成 Excel 文件保存到本机。
          </Text>
          {pickerSupported ? (
            <div style={{ background: token.colorFillQuaternary, border: `1px solid ${token.colorBorderSecondary}`, borderRadius: 8, padding: '10px 12px' }}>
              <Space wrap align="center" style={{ justifyContent: 'space-between', width: '100%' }}>
                <div>
                  <Text type="secondary">本地建档文件夹：</Text>
                  {dirName ? <Tag color="blue">{dirName}</Tag> : <Tag>尚未选择（确认时可选择）</Tag>}
                </div>
                <Button size="small" icon={<FolderOpenOutlined />} onClick={handleChooseDir} disabled={busy}>
                  {dirName ? '更换文件夹' : '选择本地文件夹'}
                </Button>
              </Space>
            </div>
          ) : (
            <Alert
              type="info"
              showIcon
              message="当前浏览环境（HTTP 或移动端）不支持网页直写指定目录，点击确认后将自动下载 Excel 至本机「下载」文件夹，请移入本地建档文件夹归档。"
            />
          )}
          {status.lastBackupAt && (
            <Text type="secondary" style={{ fontSize: 12 }}>
              上次备份：{status.lastBackupAt}（{status.lastBackupBy || '管理员'}，{status.lastFileName}）
            </Text>
          )}
        </Space>
      </Modal>
    </>
  )
}
