/** 操作日志（PRD FR-14 / 4.12 规则 3）：关键操作留痕查询 */
import { useCallback, useEffect, useState } from 'react'
import { Button, DatePicker, Table, Typography } from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { systemApi } from '@/api/system'
import { fmtDateTime } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import { ROLE_LABEL, type OperationLog } from '@/types'

const { Text } = Typography

export default function SystemLogs() {
  const [rows, setRows] = useState<OperationLog[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [pageNum, setPageNum] = useState(1)
  const [start, setStart] = useState<Dayjs>(dayjs().add(-7, 'day'))
  const [end, setEnd] = useState<Dayjs>(dayjs())
  const isMobile = useIsMobile()

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await systemApi.logs(start.format('YYYY-MM-DD'), end.format('YYYY-MM-DD'), pageNum, 20)
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [start, end, pageNum])

  useEffect(() => {
    load()
  }, [load])

  const columns: ColumnsType<OperationLog> = [
    { title: '时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    { title: '操作人', dataIndex: 'realName', width: 100 },
    { title: '角色', dataIndex: 'role', width: 90, render: (r: OperationLog['role']) => ROLE_LABEL[r] },
    { title: '动作', dataIndex: 'action', width: 110 },
    { title: '对象', dataIndex: 'target', width: 140, ellipsis: true },
    { title: '详情', dataIndex: 'detail', ellipsis: true },
    { title: 'IP', dataIndex: 'ip', width: 120 },
  ]

  const pagination: TablePaginationConfig = {
    current: pageNum,
    pageSize: 20,
    total,
    showTotal: (t) => `共 ${t} 条`,
    onChange: setPageNum,
  }

  return (
    <PageCard
      title="操作日志"
      tools={
        <>
          {/* 窄屏日期选择器收窄（同 Reports/Export 口径），避免「至」孤行 */}
          <DatePicker size="small" style={isMobile ? { width: 128 } : undefined} value={start} onChange={(v) => v && setStart(v)} format="YYYY-MM-DD" />
          <span>至</span>
          <DatePicker size="small" style={isMobile ? { width: 128 } : undefined} value={end} onChange={(v) => v && setEnd(v)} format="YYYY-MM-DD" />
          <Button size="small" icon={<ReloadOutlined />} onClick={() => { setPageNum(1); load() }}>查询</Button>
        </>
      }
    >
      <Table
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={pagination}
        // 手机窄屏才横向滚动，桌面保持列宽自适应
        scroll={isMobile ? { x: 820 } : undefined}
      />
      <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
        记录登录、消课、续费、课时调整、学员增删改等关键操作（PRD 4.12）；仅超级管理员可查看
      </Text>
    </PageCard>
  )
}
