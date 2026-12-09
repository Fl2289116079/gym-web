/** 消课记录查询（PRD FR-09 / 4.8）：
 *  v1.2.0：新增按学员姓名搜索；不限次学员的记录只显示签到时间，姓名后缀「（不限次）」。
 *  v1.3.0：打开时默认按天浏览（仅显示当天记录），下方可左右翻页（一页一天）；
 *  上方多维查询功能保持不变——输入任意条件查询后自动切入条件查询模式，可一键返回今天。 */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, DatePicker, Input, Select, Space, Table, Tag, Typography } from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { LeftOutlined, ReloadOutlined, RightOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { consumptionApi, coachApi, studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import { useDictStore } from '@/stores/dict'
import { fmtDateTime } from '@/utils/format'
import { SOURCE_LABEL, type Coach, type Consumption, type Student } from '@/types'

const { Text } = Typography
const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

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

  // 模式：day=默认按天翻页（打开仅显示当天，一页一天）；search=多维条件查询
  const [mode, setMode] = useState<'day' | 'search'>('day')
  const [browseDate, setBrowseDate] = useState<Dayjs>(() => dayjs())

  // 条件查询筛选状态（保留原有全部筛选维度）
  const [studentId, setStudentId] = useState<number | undefined>()
  const [nameInput, setNameInput] = useState('')
  const [studentName, setStudentName] = useState('')
  const [start, setStart] = useState<Dayjs | null>(null)
  const [end, setEnd] = useState<Dayjs | null>(null)
  const [coachId, setCoachId] = useState<number | undefined>()
  const [project, setProject] = useState<string | undefined>()
  const [source, setSource] = useState<Consumption['source'] | undefined>()

  const [students, setStudents] = useState<Student[]>([])
  const [coaches, setCoaches] = useState<Coach[]>([])

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const params = mode === 'day'
        ? {
            start: browseDate.format('YYYY-MM-DD'),
            end: browseDate.format('YYYY-MM-DD'),
            pageNum,
            pageSize: 100,
          }
        : {
            studentId,
            studentName: studentName || undefined,
            start: start ? start.format('YYYY-MM-DD') : undefined,
            end: end ? end.format('YYYY-MM-DD') : undefined,
            coachId,
            project,
            source,
            pageNum,
            pageSize,
          }
      const data = await consumptionApi.list(params)
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [mode, browseDate, studentId, studentName, start, end, coachId, project, source, pageNum, pageSize])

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

  const isToday = browseDate.isSame(dayjs(), 'day')

  const shiftDay = (offset: number) => {
    const next = browseDate.add(offset, 'day')
    if (next.isAfter(dayjs(), 'day')) return
    setBrowseDate(next)
    setMode('day')
    setPageNum(1)
  }

  /** 清空筛选并回到按天浏览（今天） */
  const resetToToday = () => {
    setStudentId(undefined)
    setNameInput('')
    setStudentName('')
    setStart(null)
    setEnd(null)
    setCoachId(undefined)
    setProject(undefined)
    setSource(undefined)
    setBrowseDate(dayjs())
    setMode('day')
    setPageNum(1)
  }

  /** 是否存在任意查询条件 */
  const hasAnyFilter = (override?: {
    studentId?: number
    studentName?: string
    start?: Dayjs | null
    end?: Dayjs | null
    coachId?: number
    project?: string
    source?: Consumption['source']
  }) => {
    const sid = override && 'studentId' in override ? override.studentId : studentId
    const sname = override && 'studentName' in override ? override.studentName : studentName
    const st = override && 'start' in override ? override.start : start
    const ed = override && 'end' in override ? override.end : end
    const cid = override && 'coachId' in override ? override.coachId : coachId
    const proj = override && 'project' in override ? override.project : project
    const src = override && 'source' in override ? override.source : source
    return Boolean(sid || sname || st || ed || cid || proj || src)
  }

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

  const searchPagination: TablePaginationConfig = {
    current: pageNum,
    pageSize,
    total,
    showSizeChanger: true,
    showTotal: (t) => `共 ${t} 条消课记录`,
    onChange: (p, s) => { setPageNum(p); setPageSize(s) },
  }

  const dayLabel = `${browseDate.format('YYYY-MM-DD')}（${isToday ? '今天' : WEEKDAYS[browseDate.day()]}）`

  return (
    <Card
      title={
        <Space size={8}>
          <span>消课记录</span>
          {mode === 'day'
            ? <Tag color={isToday ? 'blue' : 'default'}>{dayLabel}</Tag>
            : <Tag color="geekblue">条件查询</Tag>}
        </Space>
      }
      extra={<Text type="secondary">{mode === 'day' ? `当日共 ${total} 条` : `共 ${total} 条消课记录`}</Text>}
    >
      <Space wrap style={{ marginBottom: 16 }}>
        <Input.Search
          style={{ width: 160 }}
          placeholder="学员姓名"
          allowClear
          value={nameInput}
          onChange={(e) => {
            const v = e.target.value
            setNameInput(v)
            if (!v) {
              setStudentName('')
              if (!hasAnyFilter({ studentName: '' })) setMode('day')
              setPageNum(1)
            }
          }}
          onSearch={(v) => {
            const trimmed = v.trim()
            setStudentName(trimmed)
            setMode(hasAnyFilter({ studentName: trimmed }) ? 'search' : 'day')
            setPageNum(1)
          }}
        />
        <Select
          showSearch
          allowClear
          style={{ width: 170 }}
          placeholder="指定学员"
          optionFilterProp="label"
          value={studentId}
          onChange={(v) => {
            setStudentId(v)
            setMode(hasAnyFilter({ studentId: v }) ? 'search' : 'day')
            setPageNum(1)
          }}
          options={students.map((s) => ({ label: `${s.name}（${s.project}）`, value: s.id }))}
        />
        <DatePicker
          placeholder="开始日期"
          value={start}
          onChange={(v) => {
            setStart(v)
            setMode(hasAnyFilter({ start: v }) ? 'search' : 'day')
            setPageNum(1)
          }}
          format="YYYY-MM-DD"
        />
        <DatePicker
          placeholder="结束日期"
          value={end}
          onChange={(v) => {
            setEnd(v)
            setMode(hasAnyFilter({ end: v }) ? 'search' : 'day')
            setPageNum(1)
          }}
          format="YYYY-MM-DD"
        />
        {manager && (
          <Select
            allowClear
            style={{ width: 110 }}
            placeholder="教练"
            value={coachId}
            onChange={(v) => {
              setCoachId(v)
              setMode(hasAnyFilter({ coachId: v }) ? 'search' : 'day')
              setPageNum(1)
            }}
            options={coaches.map((c) => ({ label: c.name, value: c.id }))}
          />
        )}
        <Select
          allowClear
          style={{ width: 110 }}
          placeholder="项目"
          value={project}
          onChange={(v) => {
            setProject(v)
            setMode(hasAnyFilter({ project: v }) ? 'search' : 'day')
            setPageNum(1)
          }}
          options={dict.projects.map((p) => ({ label: p.label, value: p.label }))}
        />
        <Select
          allowClear
          style={{ width: 110 }}
          placeholder="来源"
          value={source}
          onChange={(v) => {
            setSource(v)
            setMode(hasAnyFilter({ source: v }) ? 'search' : 'day')
            setPageNum(1)
          }}
          options={Object.entries(SOURCE_LABEL).map(([v, label]) => ({ label, value: v }))}
        />
        <Button
          type="primary"
          icon={<ReloadOutlined />}
          onClick={() => {
            const trimmed = nameInput.trim()
            if (trimmed !== studentName) setStudentName(trimmed)
            if (hasAnyFilter({ studentName: trimmed })) {
              setMode('search')
            }
            setPageNum(1)
            load()
          }}
        >
          查询
        </Button>
        {(mode === 'search' || !isToday) && (
          <Button onClick={resetToToday}>返回今天</Button>
        )}
      </Space>

      <Table
        rowKey="id"
        size="middle"
        loading={loading}
        columns={columns}
        dataSource={rows}
        pagination={
          mode === 'search'
            ? searchPagination
            : total > 100
              ? { current: pageNum, pageSize: 100, total, onChange: (p) => setPageNum(p) }
              : false
        }
        locale={{ emptyText: mode === 'day' ? `${browseDate.format('YYYY-MM-DD')} 暂无消课记录` : '暂无符合条件的消课记录' }}
        scroll={{ x: 1200 }}
      />

      {/* 按天翻页（v1.3.0）：默认打开只显示当天，下方左右翻页，一页一天 */}
      {mode === 'day' && (
        <div
          style={{
            display: 'flex',
            justifyContent: 'center',
            alignItems: 'center',
            gap: 16,
            marginTop: 16,
            flexWrap: 'wrap',
          }}
        >
          <Button icon={<LeftOutlined />} onClick={() => shiftDay(-1)}>前一天</Button>
          <Text strong>{dayLabel} · 共 {total} 条</Text>
          <Button disabled={isToday} onClick={() => shiftDay(1)}>
            后一天 <RightOutlined />
          </Button>
        </div>
      )}
    </Card>
  )
}
