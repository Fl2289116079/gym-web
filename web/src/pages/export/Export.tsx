/** 数据导出与本地备份（PRD FR-11 / 4.10）：
 *  v1.3.0：新增「月度学员数据本地备份」区块（本地建档文件夹绑定 / 浏览器下载兜底 + 每月手动确认 + 最近记录）。 */
import { useCallback, useEffect, useState } from 'react'
import { Alert, Button, Card, DatePicker, Flex, Radio, Space, Table, Tag, Typography, message } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { FolderOpenOutlined, SafetyCertificateOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { backupApi, exportApi, type ExportFormat } from '@/api/system'
import { fmtDateTime } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import {
  BACKUP_STATUS_UPDATED_EVENT,
  getSavedBackupDir,
  isDirectoryPickerSupported,
  notifyBackupStatusUpdated,
  pickBackupDir,
  saveBackupFileLocally,
} from '@/utils/localBackup'
import type { MonthlyBackupLog, MonthlyBackupStatus } from '@/types'

const { Text, Title } = Typography

export default function Export() {
  // 默认导出 Excel；取值 xlsx/csv 即接口 format 参数与文件后缀（PRD 4.10 规则 1）
  const [format, setFormat] = useState<ExportFormat>('xlsx')
  const [start, setStart] = useState<Dayjs>(dayjs().add(-1, 'year'))
  const [end, setEnd] = useState<Dayjs>(dayjs())
  const [busy, setBusy] = useState(false)
  const [backupBusy, setBackupBusy] = useState(false)
  const [backupStatus, setBackupStatus] = useState<MonthlyBackupStatus | null>(null)
  const [dirName, setDirName] = useState('')
  const pickerSupported = isDirectoryPickerSupported()
  // 手机窄屏收窄日期选择器（120px：360 宽的手机上起止日期加「至」也能排进一行，不会折成「至」孤悬行尾）
  const isMobile = useIsMobile()
  const datePickerStyle = isMobile ? { width: 120 } : undefined

  const loadBackupStatus = useCallback(() => {
    backupApi.monthlyStatus().then(setBackupStatus).catch(() => undefined)
    if (pickerSupported) {
      getSavedBackupDir().then((h) => setDirName(h?.name ?? '')).catch(() => undefined)
    }
  }, [pickerSupported])

  useEffect(() => {
    loadBackupStatus()
    window.addEventListener(BACKUP_STATUS_UPDATED_EVENT, loadBackupStatus)
    return () => window.removeEventListener(BACKUP_STATUS_UPDATED_EVENT, loadBackupStatus)
  }, [loadBackupStatus])

  const guard = async (fn: () => Promise<void>) => {
    setBusy(true)
    try {
      await fn()
      message.success('导出已开始下载')
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBusy(false)
    }
  }

  const handleChooseDir = async () => {
    try {
      const handle = await pickBackupDir()
      if (handle) {
        setDirName(handle.name)
        message.success(`已绑定本地建档文件夹：${handle.name}`)
      }
    } catch {
      message.error('选择本地文件夹失败')
    }
  }

  const handleMonthlyBackup = async () => {
    setBackupBusy(true)
    try {
      const handle = pickerSupported ? await getSavedBackupDir() : null
      const { blob, filename } = await backupApi.monthlyFile()
      const saved = await saveBackupFileLocally(blob, filename, handle)
      const updated = await backupApi.confirmMonthly(filename, saved.folderName)
      setBackupStatus(updated)
      notifyBackupStatusUpdated()
      message.success(
        saved.mode === 'folder'
          ? `已备份全部学员数据至本地文件夹「${saved.folderName}」：${filename}`
          : `已下载全部学员备份文件（${filename}），请移入本地建档文件夹`,
      )
    } catch {
      /* 拦截器已提示 */
    } finally {
      setBackupBusy(false)
    }
  }

  const backupColumns: ColumnsType<MonthlyBackupLog> = [
    { title: '月份', dataIndex: 'backupMonth', width: 90 },
    { title: '备份文件', dataIndex: 'fileName', ellipsis: true },
    { title: '本地文件夹', dataIndex: 'folderName', width: 130, render: (v: string) => v || '浏览器下载' },
    { title: '学员数', dataIndex: 'studentCount', width: 80 },
    { title: '确认人', dataIndex: 'operatorName', width: 90 },
    { title: '时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
  ]

  return (
    <Card title="数据导出与备份">
      <Text type="secondary" style={{ display: 'block', marginBottom: 20 }}>
        可将学员名单、消课记录导出为 Excel（默认）或 CSV（Excel 兼容），另有 Excel 综合报表与每月学员数据本地建档备份（PRD 4.10）。
        CSV 采用 UTF-8 BOM 编码，Excel 直接打开不乱码。
      </Text>

      <Space direction="vertical" size={16} style={{ width: '100%', maxWidth: 760 }}>
        {/* 月度学员数据本地备份（v1.3.0） */}
        <Card
          size="small"
          title={
            <Space>
              <SafetyCertificateOutlined style={{ color: '#4F6BED' }} />
              <span>月度学员数据本地备份（每月一次）</span>
              {backupStatus && (
                backupStatus.backedUpThisMonth
                  ? <Tag color="green">本月（{backupStatus.currentMonth}）已备份</Tag>
                  : <Tag color="orange">本月（{backupStatus.currentMonth}）待备份</Tag>
              )}
            </Space>
          }
        >
          <Text type="secondary" style={{ display: 'block', marginBottom: 10 }}>
            每月首次进入系统会自动提醒确认备份，仅备份全部在册学员数据（当前共 {backupStatus?.studentCount ?? 0} 名，含卡类型与积分）。
          </Text>

          {pickerSupported ? (
            <Space wrap align="center" style={{ marginBottom: 12 }}>
              <Text>本地建档文件夹：</Text>
              {dirName ? <Tag color="blue">{dirName}</Tag> : <Tag>未绑定（点击右侧选择，未绑定则走浏览器下载）</Tag>}
              <Button size="small" icon={<FolderOpenOutlined />} onClick={handleChooseDir} disabled={backupBusy}>
                {dirName ? '更换本地文件夹' : '选择本地建档文件夹'}
              </Button>
            </Space>
          ) : (
            <Alert
              type="info"
              showIcon
              style={{ marginBottom: 12 }}
              message="当前为 HTTP 或移动浏览环境，确认备份后将自动下载 Excel 文件到本地「下载」目录，请归档至本地建档文件夹（启用 HTTPS 后可在桌面 Chrome/Edge 绑定固定本地文件夹）。"
            />
          )}

          <div>
            <Button type="primary" loading={backupBusy} onClick={handleMonthlyBackup}>
              立即备份学员数据并确认
            </Button>
          </div>

          {backupStatus && backupStatus.recentLogs.length > 0 && (
            <Table
              rowKey="id"
              size="small"
              style={{ marginTop: 14 }}
              columns={backupColumns}
              dataSource={backupStatus.recentLogs}
              pagination={false}
              scroll={isMobile ? { x: 640 } : undefined}
            />
          )}
        </Card>

        <Card size="small">
          <Title level={5}>学员名单（{format === 'csv' ? 'CSV' : 'Excel'}）</Title>
          <Text type="secondary">导出全部学员档案字段（含账号状态、所属教练）</Text>
          <div style={{ marginTop: 12 }}>
            <Radio.Group
              value={format}
              onChange={(e) => setFormat(e.target.value as ExportFormat)}
              options={[{ label: 'Excel', value: 'xlsx' }, { label: 'CSV', value: 'csv' }]}
            />
          </div>
          <Button
            type="primary" style={{ marginTop: 12 }} loading={busy}
            onClick={() => guard(() => exportApi.students(format))}
          >
            导出学员名单
          </Button>
        </Card>

        <Card size="small">
          <Title level={5}>消课记录（{format === 'csv' ? 'CSV' : 'Excel'}）</Title>
          <Text type="secondary">按日期区间导出消课明细（默认最近 1 年，对齐单机版）</Text>
          {/* 块级折行容器（Flex 而非 Space）：手机窄屏下起止日期分两行不撑破卡片，桌面下按钮仍另起一行 */}
          <Flex wrap gap={8} align="center" style={{ marginTop: 12 }}>
            <DatePicker style={datePickerStyle} value={start} onChange={(v) => v && setStart(v)} format="YYYY-MM-DD" />
            <span>至</span>
            <DatePicker style={datePickerStyle} value={end} onChange={(v) => v && setEnd(v)} format="YYYY-MM-DD" />
          </Flex>
          <Button
            type="primary" style={{ marginTop: 12 }} loading={busy}
            onClick={() => guard(() => exportApi.records(format, start.format('YYYY-MM-DD'), end.format('YYYY-MM-DD')))}
          >
            导出消课记录
          </Button>
        </Card>

        <Card size="small">
          <Title level={5}>综合报表（Excel，双 Sheet）</Title>
          <Text type="secondary">Sheet1 学员名单 + Sheet2 消课记录，默认最近 1 年（对齐单机版 ExportTab）</Text>
          <Button
            type="primary" style={{ marginTop: 12 }} loading={busy}
            onClick={() => guard(() => exportApi.report())}
          >
            导出综合报表
          </Button>
        </Card>
      </Space>

      <Text type="secondary" style={{ display: 'block', marginTop: 16 }}>
        文件命名规则：学员名单_日期.xlsx、消课记录_起止日期.xlsx、综合报表_日期.xlsx（选 CSV 时后缀为 .csv）；导出权限：分馆长/超管（PRD 4.10）
      </Text>
    </Card>
  )
}
