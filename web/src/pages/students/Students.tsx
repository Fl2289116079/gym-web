/** 学员管理（PRD FR-03）：列表筛选 + 预警着色 + 全部操作 */
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Button, Card, Checkbox, Input, Popconfirm, Select, Space, Table,
  Tag, Typography, message,
} from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { studentApi, coachApi } from '@/api/students'
import { useDictStore } from '@/stores/dict'
import { useAuthStore } from '@/stores/auth'
import { getAlerts, alertRowStyle, currentThreshold } from '@/utils/alert'
import { fmtDate } from '@/utils/format'
import { mobileColumns, useIsMobile } from '@/utils/responsive'
import type { Coach, Student } from '@/types'
import StudentFormModal from './StudentFormModal'
import StudentDetailDrawer from './StudentDetailDrawer'
import RenewModal from './RenewModal'
import AdjustModal from './AdjustModal'

const { Text } = Typography

/** 写权限：学员档案增删改仅分馆长/超管（PRD 3.2 权限矩阵） */
function canWrite(role?: string): boolean {
  return role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
}

export default function Students() {
  const role = useAuthStore((s) => s.user?.role)
  const writable = canWrite(role)
  const dict = useDictStore()
  const isMobile = useIsMobile()

  const [rows, setRows] = useState<Student[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [query, setQuery] = useState<{ project?: string; keyword?: string; alertOnly?: boolean }>({})
  const [pageNum, setPageNum] = useState(1)
  const [pageSize, setPageSize] = useState(20)
  const [selected, setSelected] = useState<number[]>([])
  const [coaches, setCoaches] = useState<Coach[]>([])

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<Student | null>(null)
  const [detail, setDetail] = useState<Student | null>(null)
  const [renewTarget, setRenewTarget] = useState<Student | null>(null)
  const [adjustTarget, setAdjustTarget] = useState<Student | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await studentApi.list({ ...query, pageNum, pageSize })
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [query, pageNum, pageSize])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
    load()
  }, [load])

  useEffect(() => {
    // 教练列表用于筛选与表单下拉
    coachApi.list().then(setCoaches).catch(() => undefined)
  }, [])

  const threshold = currentThreshold()
  /** 预警统计（PRD 4.3：底部统计行） */
  const alertCount = useMemo(
    () => rows.filter((r) => getAlerts(r.lessonCount, r.expireDate, threshold).expired
      || getAlerts(r.lessonCount, r.expireDate, threshold).lowLesson
      || getAlerts(r.lessonCount, r.expireDate, threshold).nearExpire).length,
    [rows, threshold],
  )

  const columns: ColumnsType<Student> = [
    { title: '姓名', dataIndex: 'name', width: 90, render: (v: string) => <Text strong>{v}</Text> },
    { title: '家长电话', dataIndex: 'parentPhone', width: 120 },
    { title: '项目', dataIndex: 'project', width: 90 },
    { title: '剩余课时', dataIndex: 'lessonCount', width: 85, render: (v: number) => <Text strong>{v}</Text> },
    { title: '积分', dataIndex: 'pointCount', width: 70, render: (v: number) => v ?? 0 },
    { title: '到期时间', dataIndex: 'expireDate', width: 105, render: (v: string, r) => renderExpire(v, r) },
    { title: '课时类型', dataIndex: 'lessonType', width: 95 },
    { title: '所属教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '未分配' },
    {
      title: '学员账号', dataIndex: 'accountStatus', width: 95,
      // 后端 non_null 序列化会省略 null 字段 → 前端拿到 undefined，必须用 ==null 同时覆盖 null/undefined
      render: (s: number | null) =>
        s == null ? <Tag>未开通</Tag> : s === 1 ? <Tag color="green">启用</Tag> : <Tag color="red">停用</Tag>,
    },
    {
      title: '预警', key: 'alert', width: 120,
      render: (_, r) => {
        const flags = getAlerts(r.lessonCount, r.expireDate, threshold)
        const tags: React.ReactNode[] = []
        if (r.lessonCount <= 0) tags.push(<Tag key="none">无课时</Tag>)
        else if (flags.lowLesson) tags.push(<Tag key="low" color="orange">课时少</Tag>)
        if (flags.nearExpire) tags.push(<Tag key="near" color="volcano">临到期</Tag>)
        if (flags.expired) tags.push(<Tag key="exp" color="red">已到期</Tag>)
        return tags.length ? tags : '-'
      },
    },
    { title: '备注', dataIndex: 'remark', ellipsis: true },
    {
      // 手机窄屏：按钮折成两行、列宽收窄，五个操作一屏内全部可见（mobileColumns 会取消右侧固定）
      title: '操作', key: 'op', width: isMobile ? (writable ? 160 : 60) : 250, fixed: 'right',
      render: (_, r) => (
        /* e.stopPropagation()：防止操作按钮点击冒泡到整行 onClick 误开详情抽屉 */
        <Space size={4} wrap={isMobile}>
          <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setDetail(r) }}>详情</Button>
          {writable && (
            <>
              <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setEditing(r); setFormOpen(true) }}>编辑</Button>
              <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setRenewTarget(r) }}>续费</Button>
              <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setAdjustTarget(r) }}>调整</Button>
              <Popconfirm
                title="确认归档该学员？"
                description={`姓名：${r.name}｜项目：${r.project}｜剩余课时：${r.lessonCount}。归档后默认列表不再显示，历史消课与续费记录完整保留（PRD 4.3）。`}
                okText="确认归档"
                okButtonProps={{ danger: true }}
                onConfirm={async () => {
                  await studentApi.archive(r.id)
                  message.success('学员已归档')
                  load()
                }}
              >
                <Button type="link" size="small" danger onClick={(e) => e.stopPropagation()}>删除</Button>
              </Popconfirm>
            </>
          )}
        </Space>
      ),
    },
  ]

  // 整行预警着色（PRD 4.3 规则 5）：通过 onRow 注入样式
  function renderExpire(v: string, r: Student): React.ReactNode {
    const flags = getAlerts(r.lessonCount, r.expireDate, threshold)
    return flags.expired ? <Text type="danger">{fmtDate(v)}</Text> : fmtDate(v)
  }

  const pagination: TablePaginationConfig = {
    current: pageNum,
    pageSize,
    total,
    showSizeChanger: true,
    showTotal: (t) => `共 ${t} 条`,
    onChange: (p, s) => { setPageNum(p); setPageSize(s) },
  }

  return (
    <Card
      title={role === 'COACH' ? '我的学员' : '学员管理'}
      extra={<Text type="secondary">共 {total} 名学员 | {alertCount} 名预警</Text>}
    >
      <Space wrap style={{ marginBottom: 16 }}>
        <Select
          style={{ width: 120 }}
          placeholder="项目"
          allowClear
          value={query.project}
          onChange={(v) => { setQuery((q) => ({ ...q, project: v })); setPageNum(1) }}
          options={[{ label: '全部', value: '' }, ...dict.projects.map((p) => ({ label: p.label, value: p.label }))]}
        />
        <Input.Search
          style={{ width: 220 }}
          placeholder="姓名 / 电话"
          allowClear
          onSearch={(v) => { setQuery((q) => ({ ...q, keyword: v })); setPageNum(1) }}
        />
        <Checkbox
          checked={query.alertOnly}
          onChange={(e) => { setQuery((q) => ({ ...q, alertOnly: e.target.checked })); setPageNum(1) }}
        >
          仅显示预警学员
        </Checkbox>
        <Button icon={<ReloadOutlined />} onClick={() => { dict.load().catch(() => undefined); load() }}>刷新</Button>
        {writable && (
          <Button type="primary" icon={<PlusOutlined />} onClick={() => { setEditing(null); setFormOpen(true) }}>
            新增学员
          </Button>
        )}
      </Space>

      <Table
        rowKey="id"
        size="middle"
        loading={loading}
        columns={isMobile ? mobileColumns(columns) : columns}
        dataSource={rows}
        pagination={pagination}
        rowSelection={writable ? {
          selectedRowKeys: selected,
          onChange: (keys) => setSelected(keys as number[]),
        } : undefined}
        onRow={(r) => ({
          onClick: () => setDetail(r),
          onDoubleClick: () => setDetail(r),
          style: {
            cursor: 'pointer',
            ...alertRowStyle(getAlerts(r.lessonCount, r.expireDate, threshold), r.lessonCount),
          },
        })}
        scroll={{ x: 1270 }}
      />

      {formOpen && (
        <StudentFormModal
          open
          student={editing}
          coaches={coaches}
          onCancel={() => setFormOpen(false)}
          onSaved={() => { setFormOpen(false); load() }}
        />
      )}

      {detail && <StudentDetailDrawer student={detail} onClose={() => setDetail(null)} onSaved={load} />}

      {renewTarget && (
        <RenewModal student={renewTarget} onCancel={() => setRenewTarget(null)} onSaved={() => { setRenewTarget(null); load() }} />
      )}

      {adjustTarget && (
        <AdjustModal student={adjustTarget} onCancel={() => setAdjustTarget(null)} onSaved={() => { setAdjustTarget(null); load() }} />
      )}
    </Card>
  )
}
