/** 消课记录查询（PRD FR-09 / 4.8）：多维筛选 + 分页 + 统计条 */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, DatePicker, Select, Space, Table, Typography } from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { consumptionApi, coachApi, studentApi } from '@/api/students'
import { useDictStore } from '@/stores/dict'
import { fmtDateTime } from '@/utils/format'
import { SOURCE_LABEL, type Coach, type Consumption, type Student } from '@/types'

const { Text } = Typography

export default function Records() {
  const dict = useDictStore()
  const [rows, setRows] = useState<Consumption[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [pageNum, setPageNum] = useState(1)
  const [pageSize, setPageSize] = useState(20)

  // 筛选条件（默认最近 1 个月，PRD 4.8 / 对齐单机版 records_tab）
  const [studentId, setStudentId] = useState<number | undefined>()
  const [start, setStart] = useState<Dayjs>(dayjs().add(-1, 'month'))
  const [end, setEnd] = useState<Dayjs>(dayjs())
  const [coachId, setCoachId] = useState<number | undefined>()
  const [project, setProject] = useState<string | undefined>()
  const [source, setSource] = useState<Consumption['source'] | undefined>()

  const [students, setStudents] = useState<Student[]>([])
  const [coaches, setCoaches] = useState<Coach[]>([])

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await consumptionApi.list({
        studentId,
        start: start.format('YYYY-MM-DD'),
        end: end.format('YYYY-MM-DD'),
        coachId,
        project,
        source,
        pageNum,
        pageSize,
      })
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [studentId, start, end, coachId, project, source, pageNum, pageSize])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
    studentApi.list({ pageNum: 1, pageSize: 500 }).then((d) => setStudents(d.list)).catch(() => undefined)
    coachApi.list().then(setCoaches).catch(() => undefined)
  }, [dict])

  useEffect(() => {
    load()
  }, [load])

  const columns: ColumnsType<Consumption> = [
    { title: 'ID', dataIndex: 'id', width: 60 },
    { title: '学员姓名', dataIndex: 'studentName', width: 90 },
    { title: '消课时间', dataIndex: 'consumeTime', width: 160, render: fmtDateTime },
    { title: '消课前课时', dataIndex: 'beforeCount', width: 95 },
    { title: '消课后课时', dataIndex: 'afterCount', width: 95 },
    { title: '课时类型', dataIndex: 'lessonType', width: 90 },
    { title: '项目', dataIndex: 'project', width: 85 },
    { title: '任课教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '-' },
    { title: '操作人', dataIndex: 'operatorName', width: 90, render: (v: string | null) => v ?? '-' },
    {
      title: '来源', dataIndex: 'source', width: 90,
      render: (v: Consumption['source']) => SOURCE_LABEL[v],
    },
  ]

  const pagination: TablePaginationConfig = {
    current: pageNum,
    pageSize,
    total,
    showSizeChanger: true,
    showTotal: (t) => `共 ${t} 条消课记录`,
    onChange: (p, s) => { setPageNum(p); setPageSize(s) },
  }

  return (
    <Card
      title="消课记录"
      extra={<Text type="secondary">共 {total} 条消课记录</Text>}
    >
      <Space wrap style={{ marginBottom: 16 }}>
        <Select
          showSearch
          allowClear
          style={{ width: 160 }}
          placeholder="全部学员"
          optionFilterProp="label"
          value={studentId}
          onChange={(v) => { setStudentId(v); setPageNum(1) }}
          options={students.map((s) => ({ label: `${s.name}（${s.project}）`, value: s.id }))}
        />
        <DatePicker value={start} onChange={(v) => { setStart(v ?? dayjs()); setPageNum(1) }} format="YYYY-MM-DD" />
        <DatePicker value={end} onChange={(v) => { setEnd(v ?? dayjs()); setPageNum(1) }} format="YYYY-MM-DD" />
        <Select
          allowClear
          style={{ width: 110 }}
          placeholder="教练"
          value={coachId}
          onChange={(v) => { setCoachId(v); setPageNum(1) }}
          options={coaches.map((c) => ({ label: c.name, value: c.id }))}
        />
        <Select
          allowClear
          style={{ width: 110 }}
          placeholder="项目"
          value={project}
          onChange={(v) => { setProject(v); setPageNum(1) }}
          options={dict.projects.map((p) => ({ label: p.label, value: p.label }))}
        />
        <Select
          allowClear
          style={{ width: 110 }}
          placeholder="来源"
          value={source}
          onChange={(v) => { setSource(v); setPageNum(1) }}
          options={Object.entries(SOURCE_LABEL).map(([v, label]) => ({ label, value: v }))}
        />
        <Button type="primary" icon={<ReloadOutlined />} onClick={() => { setPageNum(1); load() }}>查询</Button>
      </Space>

      <Table
        rowKey="id"
        size="middle"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={pagination}
        scroll={{ x: 1100 }}
      />
    </Card>
  )
}
