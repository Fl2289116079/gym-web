/** 学员积分区块（PRD FR-15）：积分记录（分页）+「增加积分」入口 */
import { useEffect, useState } from 'react'
import { Button, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined } from '@ant-design/icons'
import { studentApi } from '@/api/students'
import { fmtDateTime, fmtDelta } from '@/utils/format'
import { POINT_TYPE_LABEL } from '@/types'
import type { PointLog, PointType, Student } from '@/types'
import PointAddModal from './PointAddModal'

const { Text } = Typography
const PAGE_SIZE = 10

/**
 * pointCount 由抽屉持有：props.student 是列表行的快照，加分后余额要靠返回值更新，不能回读快照。
 */
export default function PointSection(props: {
  student: Student
  pointCount: number
  onAdded: (after: number) => void
}) {
  const { student } = props
  const [rows, setRows] = useState<PointLog[]>([])
  const [total, setTotal] = useState(0)
  const [page, setPage] = useState(1)
  const [loading, setLoading] = useState(false)
  const [addOpen, setAddOpen] = useState(false)

  const load = (next = 1) => {
    setLoading(true)
    studentApi.pointLogs(student.id, next, PAGE_SIZE)
      .then((d) => {
        setRows(d.list)
        setTotal(d.total)
        setPage(next)
      })
      .catch(() => undefined)
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    // 只在切换学员时重新加载；翻页走表格分页事件
    // eslint-disable-next-line react-hooks/exhaustive-deps
    load(1)
  }, [student.id])

  const columns: ColumnsType<PointLog> = [
    { title: '时间', dataIndex: 'createdAt', width: 150, render: fmtDateTime },
    {
      title: '类型', dataIndex: 'type', width: 90,
      render: (t: PointType) => <Tag color={t === 'DAILY_REWARD' ? 'gold' : 'blue'}>{POINT_TYPE_LABEL[t] ?? t}</Tag>,
    },
    {
      title: '积分变动', dataIndex: 'delta', width: 90,
      render: (v: number) => <Text type={v < 0 ? 'danger' : 'success'} strong>{fmtDelta(v)}</Text>,
    },
    { title: '变动后余额', dataIndex: 'afterCount', width: 100 },
    // 操作人账号已不存在（或系统发放）时显示「系统」；non_null 序列化下可能拿到 undefined
    { title: '操作人', dataIndex: 'operatorName', width: 90, render: (v?: string | null) => v || '系统' },
    { title: '备注', dataIndex: 'remark', ellipsis: true, render: (v: string) => v || '-' },
  ]

  return (
    <>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 8 }}>
        <Text type="secondary" style={{ fontSize: 12 }}>共 {total} 条</Text>
        <Button size="small" icon={<PlusOutlined />} onClick={() => setAddOpen(true)}>增加积分</Button>
      </div>
      <Table
        rowKey="id"
        size="small"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={{
          current: page,
          pageSize: PAGE_SIZE,
          total,
          size: 'small',
          showSizeChanger: false,
          onChange: (p) => load(p),
        }}
        locale={{ emptyText: '暂无积分记录' }}
        scroll={{ x: 640 }}
      />
      {addOpen && (
        <PointAddModal
          student={student}
          current={props.pointCount}
          onCancel={() => setAddOpen(false)}
          onSaved={(r) => {
            setAddOpen(false)
            props.onAdded(r.after)
            load(1)
          }}
        />
      )}
    </>
  )
}
