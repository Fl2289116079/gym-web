/** 消课记录查询（PRD FR-09 / 4.8）：多维筛选（含学员姓名检索）+ 分页 + 统计条。
 *  v1.2.0：新增按学员姓名搜索；不限次学员的记录只显示签到时间，姓名后缀「（不限次）」 */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, DatePicker, Input, Select, Space, Table, Typography } from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { ReloadOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { consumptionApi, coachApi, studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import { useDictStore } from '@/stores/dict'
import { fmtDateTime } from '@/utils/format'
import { SOURCE_LABEL, type Coach, type Consumption, type Student } from '@/types'

const { Text } = Typography

/** 记录里的学员名：不限次学员加后缀，便于一眼区分（PRD 4.7.1） */
const recordStudentName = (r: Consumption): string =>
  r.unlimited ? `${r.studentName}（不限次）` : r.studentName

export default function Records() {
  const role = useAuthStore((s) => s.user?.role)
  // 教练筛选下拉只给管理侧：/coaches 对教练是 403，教练页（「消课记录」）不能请求它
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  const dict = useDictStore()
  const [rows, setRows] = useState<Consumption[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [pageNum, setPageNum] = useState(1)
  const [pageSize, setPageSize] = useState(20)

  // 筛选条件（默认最近 1 个月，PRD 4.8 / 对齐单机版 records_tab）
  const [studentId, setStudentId] = useState<number | undefined>()
  const [studentName, setStudentName] = useState<string>('')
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
        studentName: studentName || undefined,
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
  }, [studentId, studentName, start, end, coachId, project, source, pageNum, pageSize])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
    // 学员下拉按数据范围返回：教练拿到的本就只是所带学员，与记录接口的范围一致
    studentApi.listAll().then(setStudents).catch(() => undefined)
    if (manager) coachApi.list().then(setCoaches).catch(() => undefined)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [manager])

  useEffect(() => {
    load()
  }, [load])

  const columns: ColumnsType<Consumption> = [
    { title: 'ID', dataIndex: 'id', width: 60 },
    { title: '学员姓名', dataIndex: 'studentName', width: 130, render: (_: string, r) => recordStudentName(r) },
    { title: '消课时间', dataIndex: 'consumeTime', width: 160, render: fmtDateTime },
    {
      // 不限次学员的记录只体现签到时间，课时相关三列留空（PRD 4.7.1）
      title: '消课前课时', dataIndex: 'beforeCount', width: 95,
      render: (v: number, r) => (r.unlimited ? '—' : v),
    },
    {
      title: '消课后课时', dataIndex: 'afterCount', width: 95,
      render: (v: number, r) => (r.unlimited ? '—' : v),
    },
    {
      title: '消课数', dataIndex: 'lessonCount', width: 75,
      render: (v: number | undefined, r) => (r.unlimited ? '—' : v ?? 1),
    },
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
        <Input.Search
          style={{ width: 160 }}
          placeholder="学员姓名"
          allowClear
          onSearch={(v) => { setStudentName(v.trim()); setPageNum(1) }}
        />
        <Select
          showSearch
          allowClear
          style={{ width: 170 }}
          placeholder="指定学员"
          optionFilterProp="label"
          value={studentId}
          onChange={(v) => { setStudentId(v); setPageNum(1) }}
          options={students.map((s) => ({ label: `${s.name}（${s.project}）`, value: s.id }))}
        />
        <DatePicker value={start} onChange={(v) => { setStart(v ?? dayjs()); setPageNum(1) }} format="YYYY-MM-DD" />
        <DatePicker value={end} onChange={(v) => { setEnd(v ?? dayjs()); setPageNum(1) }} format="YYYY-MM-DD" />
        {manager && (
          <Select
            allowClear
            style={{ width: 110 }}
            placeholder="教练"
            value={coachId}
            onChange={(v) => { setCoachId(v); setPageNum(1) }}
            options={coaches.map((c) => ({ label: c.name, value: c.id }))}
          />
        )}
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
        scroll={{ x: 1200 }}
      />
    </Card>
  )
}
