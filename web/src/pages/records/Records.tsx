/** 消课记录查询（PRD FR-09 / 4.8）。分馆长 / 超管 / 教练共用本页，改动对三类账号一致生效。
 *  v1.2.0：按学员姓名搜索；不限次学员的记录只显示签到时间，姓名后缀「（不限次）」。
 *  v1.3.0：打开时默认按天浏览（仅显示当天记录），下方可左右翻页（一页一天）。
 *  v1.4.0：
 *  - 筛选整合进「检索目录」下拉（所属教练、任课教练、学员姓名、课程项目、仅预警学员、来源、开始/结束日期），
 *    移除「指定学员」下拉；生效中的条件以标签列在按钮旁，可单个移除。
 *  - 可带条件跳转进来：工作台折线点某天（date）、教练详情（ownerCoachId + 月份范围）。
 *  - 管理侧可按当前条件导出 xlsx（批量），或只按学员姓名导出单个学员的全部记录。
 *  - 查询条件分「草稿 / 已生效」两份：点「查询」只把草稿提交为已生效条件，请求统一由已生效条件驱动。
 *    此前点「查询」会先用旧条件立即发一次请求，状态更新后又发第二次，两次结果谁后到谁覆盖，
 *    看起来就是「页面刷新了但无反应，点第二次才显示」（需求文档 Bug 3）。
 *  v1.10.0：自动签到产生的记录可在此直接「请假」——退回当时扣的课时与积分、删除该条记录、
 *    课次名单改记请假（口径同课程详情里的教练补记请假）。 */
import { useCallback, useEffect, useRef, useState } from 'react'
import { Button, Card, Checkbox, DatePicker, Input, Popconfirm, Popover, Select, Space, Table, Tag, Typography, message } from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { DownloadOutlined, FilterOutlined, LeftOutlined, RightOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { useSearchParams } from 'react-router-dom'
import { coachApi, consumptionApi } from '@/api/students'
import { exportApi } from '@/api/system'
import { useAuthStore } from '@/stores/auth'
import { useDictStore } from '@/stores/dict'
import { fmtDateTime, idParam } from '@/utils/format'
import { useIsTouchDevice } from '@/utils/device'
import { SOURCE_LABEL, type Coach, type Consumption, type ConsumptionQuery } from '@/types'
import RecordCardList from './RecordCardList'

const { Text } = Typography
const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
const DAY_PAGE_SIZE = 100

/** 记录里的学员名：不限次学员加后缀，便于一眼区分（PRD 4.7.1） */
const recordStudentName = (r: Consumption): string =>
  r.unlimited ? `${r.studentName}（不限次）` : r.studentName

/** 检索目录里的条件；start / end 为 null 表示没选 */
interface Filters {
  /** 所属教练：学员当前归属该教练（管理侧） */
  ownerCoachId?: number
  /** 任课教练：发起这次消课的教练（管理侧） */
  coachId?: number
  studentName?: string
  project?: string
  /** 仅预警学员：学员当前触发课时少 / 临到期 / 已到期任一档 */
  alertOnly?: boolean
  source?: Consumption['source']
  start?: Dayjs | null
  end?: Dayjs | null
}

const NO_FILTERS: Filters = {}

const hasFilter = (f: Filters) =>
  Boolean(f.ownerCoachId || f.coachId || f.studentName || f.project || f.alertOnly || f.source || f.start || f.end)

const fmtDay = (d?: Dayjs | null) => (d ? d.format('YYYY-MM-DD') : undefined)

function parseDate(v: string | null): Dayjs | null {
  if (!v) return null
  const d = dayjs(v, 'YYYY-MM-DD', true)
  return d.isValid() ? d : null
}

/** 条件 → 接口参数：列表请求与导出共用，保证导出的就是屏幕上筛出来的那批 */
function toParams(f: Filters): Partial<ConsumptionQuery> {
  return {
    ownerCoachId: f.ownerCoachId,
    coachId: f.coachId,
    studentName: f.studentName?.trim() || undefined,
    project: f.project,
    alertOnly: f.alertOnly || undefined,
    source: f.source,
    start: fmtDay(f.start),
    end: fmtDay(f.end),
  }
}

function without(f: Filters, key: keyof Filters): Filters {
  const next: Filters = { ...f }
  delete next[key]
  return next
}

/** 地址栏参数（工作台折线点某天、教练详情跳转过来时带的条件），只在进入页面时读一次 */
function filtersFromUrl(sp: URLSearchParams): Filters {
  const num = (k: string) => (sp.has(k) ? idParam(sp.get(k)) : undefined)
  const source = sp.get('source')
  return {
    ownerCoachId: num('ownerCoachId'),
    coachId: num('coachId'),
    studentName: sp.get('studentName') ?? sp.get('name') ?? undefined,
    project: sp.get('project') ?? undefined,
    alertOnly: sp.get('alertOnly') === '1' || undefined,
    source: source && source in SOURCE_LABEL ? (source as Consumption['source']) : undefined,
    start: parseDate(sp.get('start')),
    end: parseDate(sp.get('end')),
  }
}

export default function Records() {
  const role = useAuthStore((s) => s.user?.role)
  // 教练相关筛选只给管理侧：/coaches 对教练是 403，教练页（「消课记录」）不能请求它
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  // 触屏设备 = 移动端形态：卡片列表替代表格（PRD V2.9 附录 C）
  const isTouch = useIsTouchDevice()
  const dict = useDictStore()
  const [searchParams, setSearchParams] = useSearchParams()

  const [rows, setRows] = useState<Consumption[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [pageNum, setPageNum] = useState(1)
  const [pageSize, setPageSize] = useState(20)

  /** 按天浏览的日期：工作台折线点某天跳转过来时是那一天，默认今天 */
  const [browseDate, setBrowseDate] = useState<Dayjs>(() => parseDate(searchParams.get('date')) ?? dayjs())
  const [urlFilters] = useState(() => filtersFromUrl(searchParams))
  /** 已生效的查询条件；tick 每次提交自增，条件没变也能手动刷新 */
  const [applied, setApplied] = useState<Filters & { tick: number }>(() => ({ ...urlFilters, tick: 0 }))
  /** 检索目录面板里的草稿：点「查询」才生效 */
  const [draft, setDraft] = useState<Filters>(urlFilters)
  const [filterOpen, setFilterOpen] = useState(false)

  const [coaches, setCoaches] = useState<Coach[]>([])
  const [exporting, setExporting] = useState(false)
  /** 正在补记请假的那条记录 ID（按钮 loading 用） */
  const [leavingId, setLeavingId] = useState<number | null>(null)
  const [revokingId, setRevokingId] = useState<number | null>(null)
  // 请求序号：只采纳最后一次发出的请求的结果，慢的旧响应回来时直接丢弃
  const seq = useRef(0)

  // 模式：没有任何条件 = 按天浏览（day）；有条件 = 条件查询（search）
  const mode: 'day' | 'search' = hasFilter(applied) ? 'search' : 'day'

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
    if (manager) coachApi.list().then(setCoaches).catch(() => undefined)
    // 条件只在进入时读一次；清掉地址栏参数，免得刷新或返回时又跳回旧条件
    if (searchParams.size > 0) setSearchParams({}, { replace: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  /** 当前生效的查询条件（不含分页） */
  const queryParams = useCallback(
    (): Partial<ConsumptionQuery> =>
      (mode === 'day' ? { start: fmtDay(browseDate), end: fmtDay(browseDate) } : toParams(applied)),
    [mode, browseDate, applied],
  )

  useEffect(() => {
    const my = ++seq.current
    setLoading(true)
    const dayMode = mode === 'day'
    consumptionApi
      .list({ ...queryParams(), pageNum, pageSize: dayMode ? DAY_PAGE_SIZE : pageSize })
      .then((data) => {
        if (my !== seq.current) return
        setRows(data.list)
        setTotal(data.total)
      })
      .catch(() => undefined)
      .finally(() => {
        if (my === seq.current) setLoading(false)
      })
  }, [queryParams, mode, pageNum, pageSize])

  const isToday = browseDate.isSame(dayjs(), 'day')
  const dayLabel = `${browseDate.format('YYYY-MM-DD')}（${isToday ? '今天' : WEEKDAYS[browseDate.day()]}）`

  const coachLabel = (id: number) => coaches.find((c) => c.id === id)?.name ?? `教练#${id}`

  /** 记录页补记请假（v1.10.0）：成功后展示服务端拼好的退回文案并刷新当前列表 */
  const leaveRecord = async (r: Consumption) => {
    setLeavingId(r.id)
    try {
      const msg = await consumptionApi.leaveRecord(r.id)
      message.success(msg || '已补记请假')
      // tick 自增触发重新查询；条件没变也能刷新
      setApplied((prev) => ({ ...prev, tick: prev.tick + 1 }))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLeavingId(null)
    }
  }

  /** 撤回手动消课记录（v2.2.0）：退回课时与积分、删除记录，服务端返回文案直接展示 */
  const revokeRecord = async (r: Consumption) => {
    setRevokingId(r.id)
    try {
      const msg = await consumptionApi.revoke(r.id)
      message.success(msg || '已撤回')
      setApplied((prev) => ({ ...prev, tick: prev.tick + 1 }))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setRevokingId(null)
    }
  }

  /** 点「查询」：草稿整体提交为已生效条件，回到第 1 页；请求由上面的 effect 统一发 */
  const apply = () => {
    const name = draft.studentName?.trim()
    if (draft.start && draft.end && draft.start.isAfter(draft.end, 'day')) {
      message.error('开始日期不能晚于结束日期')
      return
    }
    setApplied({ ...draft, studentName: name || undefined, tick: applied.tick + 1 })
    setPageNum(1)
    setFilterOpen(false)
  }

  /** 清空条件并回到今天（按天浏览） */
  const reset = () => {
    setDraft(NO_FILTERS)
    setApplied({ tick: applied.tick + 1 })
    setBrowseDate(dayjs())
    setPageNum(1)
    setFilterOpen(false)
  }

  /** 移除单个已生效条件（标签上的 ×）：草稿同步清掉，立即重新查询 */
  const removeFilter = (key: keyof Filters) => {
    setDraft(without(draft, key))
    setApplied({ ...without(applied, key), tick: applied.tick + 1 })
    setPageNum(1)
  }

  const shiftDay = (offset: number) => {
    const next = browseDate.add(offset, 'day')
    if (next.isAfter(dayjs(), 'day')) return
    setBrowseDate(next)
    setPageNum(1)
  }

  /** 管理侧导出：与列表同一批条件 */
  const exportRows = async () => {
    const range = mode === 'day'
      ? fmtDay(browseDate) ?? ''
      : `${fmtDay(applied.start) ?? '全部'}_${fmtDay(applied.end) ?? ''}`
    setExporting(true)
    try {
      await exportApi.consumptions(queryParams(), `消课记录_${range}.xlsx`)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setExporting(false)
    }
  }

  const activeTags: { key: keyof Filters; label: string }[] = []
  if (applied.ownerCoachId) activeTags.push({ key: 'ownerCoachId', label: `所属教练：${coachLabel(applied.ownerCoachId)}` })
  if (applied.coachId) activeTags.push({ key: 'coachId', label: `任课教练：${coachLabel(applied.coachId)}` })
  if (applied.studentName) activeTags.push({ key: 'studentName', label: `学员姓名：${applied.studentName}` })
  if (applied.project) activeTags.push({ key: 'project', label: `课程项目：${applied.project}` })
  if (applied.alertOnly) activeTags.push({ key: 'alertOnly', label: '仅预警学员' })
  if (applied.source) activeTags.push({ key: 'source', label: `来源：${SOURCE_LABEL[applied.source]}` })
  if (applied.start) activeTags.push({ key: 'start', label: `开始日期：${fmtDay(applied.start)}` })
  if (applied.end) activeTags.push({ key: 'end', label: `结束日期：${fmtDay(applied.end)}` })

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
    { title: '课程项目', dataIndex: 'project', width: 90 },
    { title: '任课教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '-' },
    { title: '操作人', dataIndex: 'operatorName', width: 90, render: (v: string | null) => v ?? '-' },
    {
      title: '来源', dataIndex: 'source', width: 90,
      render: (v: Consumption['source']) => SOURCE_LABEL[v],
    },
    {
      // v1.10.0：自动签到记录补记请假；v2.2.0：手动消课记录可直接撤回（退课时退积分、删记录）
      title: '操作', width: 90, fixed: 'right',
      render: (_: unknown, r) =>
        r.source === 'AUTO' ? (
          <Popconfirm
            title={`给「${recordStudentName(r)}」补记这节课的请假？`}
            description="将退回本次扣的课时与积分，并删除这条消课记录"
            okText="补记请假"
            cancelText="取消"
            onConfirm={() => leaveRecord(r)}
          >
            <Button size="small" danger loading={leavingId === r.id}>请假</Button>
          </Popconfirm>
        ) : r.source === 'BATCH' ? (
          <Popconfirm
            title={`撤回「${recordStudentName(r)}」这条消课记录？`}
            description="将退回本次扣的课时与积分，并删除这条消课记录"
            okText="撤回"
            cancelText="取消"
            onConfirm={() => revokeRecord(r)}
          >
            <Button size="small" danger loading={revokingId === r.id}>撤回</Button>
          </Popconfirm>
        ) : null,
    },
  ]

  const searchPagination: TablePaginationConfig = {
    current: pageNum,
    pageSize,
    total,
    showSizeChanger: !isTouch,
    showTotal: isTouch ? undefined : (t) => `共 ${t} 条消课记录`,
    simple: isTouch || undefined,
    onChange: (p, s) => { setPageNum(p); setPageSize(s) },
  }

  const coachOptions = coaches.filter((c) => c.status === 1).map((c) => ({ label: c.name, value: c.id }))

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
        <Popover
          trigger="click"
          placement="bottomLeft"
          open={filterOpen}
          onOpenChange={setFilterOpen}
          content={
            <Space direction="vertical" size={10} style={{ width: 264 }}>
              {manager && (
                <>
                  <Select
                    allowClear
                    showSearch
                    optionFilterProp="label"
                    style={{ width: '100%' }}
                    placeholder="所属教练（学员当前归属）"
                    value={draft.ownerCoachId}
                    onChange={(v) => setDraft({ ...draft, ownerCoachId: v })}
                    options={coachOptions}
                  />
                  <Select
                    allowClear
                    showSearch
                    optionFilterProp="label"
                    style={{ width: '100%' }}
                    placeholder="任课教练（发起消课的教练）"
                    value={draft.coachId}
                    onChange={(v) => setDraft({ ...draft, coachId: v })}
                    options={coachOptions}
                  />
                </>
              )}
              <Input
                allowClear
                placeholder="学员姓名（支持模糊匹配）"
                value={draft.studentName ?? ''}
                onChange={(e) => setDraft({ ...draft, studentName: e.target.value })}
                onPressEnter={apply}
              />
              <Select
                allowClear
                style={{ width: '100%' }}
                placeholder="课程项目"
                value={draft.project}
                onChange={(v) => setDraft({ ...draft, project: v })}
                options={dict.projects.map((p) => ({ label: p.label, value: p.label }))}
              />
              <Select
                allowClear
                style={{ width: '100%' }}
                placeholder="来源"
                value={draft.source}
                onChange={(v) => setDraft({ ...draft, source: v })}
                options={Object.entries(SOURCE_LABEL).map(([v, label]) => ({ label, value: v }))}
              />
              <DatePicker
                style={{ width: '100%' }}
                placeholder="开始日期"
                value={draft.start}
                onChange={(v) => setDraft({ ...draft, start: v })}
                format="YYYY-MM-DD"
              />
              <DatePicker
                style={{ width: '100%' }}
                placeholder="结束日期"
                value={draft.end}
                onChange={(v) => setDraft({ ...draft, end: v })}
                format="YYYY-MM-DD"
              />
              <Checkbox
                checked={Boolean(draft.alertOnly)}
                onChange={(e) => setDraft({ ...draft, alertOnly: e.target.checked || undefined })}
              >
                预警学员（课时少 / 临到期 / 已到期）
              </Checkbox>
              <Space style={{ marginTop: 4 }}>
                <Button type="primary" size="small" onClick={apply}>查询</Button>
                <Button size="small" onClick={reset}>重置</Button>
              </Space>
            </Space>
          }
        >
          <Button icon={<FilterOutlined />}>
            检索目录{activeTags.length > 0 ? `（${activeTags.length}）` : ''}
          </Button>
        </Popover>

        {activeTags.map((t) => (
          <Tag key={t.key} closable onClose={(e) => { e.preventDefault(); removeFilter(t.key) }}>
            {t.label}
          </Tag>
        ))}

        {/* 导出仅管理侧开放（PRD 4.10 导出权限；服务端同样拦截教练角色） */}
        {manager && (
          <Button icon={<DownloadOutlined />} loading={exporting} onClick={exportRows}>
            导出{total > 0 ? `（${total} 条）` : ''}
          </Button>
        )}

        {(mode === 'search' || !isToday) && <Button onClick={reset}>返回今天</Button>}
      </Space>

      {isTouch ? (
        <RecordCardList
          rows={rows}
          loading={loading}
          pagination={
            mode === 'search'
              ? searchPagination
              : { current: pageNum, pageSize: DAY_PAGE_SIZE, total, onChange: (p) => setPageNum(p) }
          }
          leavingId={leavingId}
          onLeave={leaveRecord}
          revokingId={revokingId}
          onRevoke={revokeRecord}
        />
      ) : (
        <Table
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={rows}
          pagination={
            mode === 'search'
              ? searchPagination
              : total > DAY_PAGE_SIZE
                ? { current: pageNum, pageSize: DAY_PAGE_SIZE, total, onChange: (p) => setPageNum(p) }
                : false
          }
          locale={{ emptyText: mode === 'day' ? `${browseDate.format('YYYY-MM-DD')} 暂无消课记录` : '暂无符合条件的消课记录' }}
          scroll={{ x: 1290 }}
        />
      )}

      {/* 按天翻页（v1.3.0）：默认打开只显示当天，下方左右翻页，一页一天；可直接选日期跳转 */}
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
          <DatePicker
            value={browseDate}
            allowClear={false}
            onChange={(v) => { if (v) { setBrowseDate(v); setPageNum(1) } }}
            disabledDate={(d) => d.isAfter(dayjs(), 'day')}
            format="YYYY-MM-DD"
          />
          <Text strong>{dayLabel} · 共 {total} 条</Text>
          <Button disabled={isToday} onClick={() => shiftDay(1)}>
            后一天 <RightOutlined />
          </Button>
        </div>
      )}
    </Card>
  )
}
