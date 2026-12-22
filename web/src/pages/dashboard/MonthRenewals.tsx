/** 本月续费详情（v1.3.0，工作台第 4 张卡「本月续费金额」点击进入）：
 *  展示续费金额折线图（默认本月每日，可切近 30 / 60 / 90 天）与当月续费学员明细。
 *  v1.4.0：
 *  - 工作台续费折线点某一天跳转过来（带 date）：显示那一天所在的月份，明细默认只看那一天，可切回整月；
 *    本页折线点某一天同样切到那一天。
 *  - 从教练详情跳转过来（带 coachId）：只看归属该教练的学员。 */
import { useCallback, useEffect, useRef, useState } from 'react'
import { Button, Card, Col, Radio, Row, Space, Statistic, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { ArrowLeftOutlined, ReloadOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { useNavigate, useSearchParams } from 'react-router-dom'
import ReactECharts from 'echarts-for-react'
import { dashboardApi } from '@/api/system'
import { fmtDate, fmtDateTime, fmtMoney, idParam } from '@/utils/format'
import { useThemeStore } from '@/stores/theme'
import { chartAxisTheme } from '@/utils/theme'
import { useIsTouchDevice } from '@/utils/device'
import type { MonthRenewalOverview, MonthRenewalRecord } from '@/types'

const { Text } = Typography

type RangeKey = 'month' | 30 | 60 | 90

const DAY_OPTIONS = [
  { label: '本月每日', value: 'month' },
  { label: '近 30 天', value: 30 },
  { label: '近 60 天', value: 60 },
  { label: '近 90 天', value: 90 },
]

function parseDateParam(v: string | null): Dayjs | null {
  if (!v) return null
  const d = dayjs(v, 'YYYY-MM-DD', true)
  return d.isValid() ? d : null
}

function chartPoints(data: MonthRenewalOverview | null, range: RangeKey) {
  return range === 'month' ? (data?.monthDailyTrend ?? []) : (data?.renewalTrend ?? []).slice(-range)
}

export default function MonthRenewals() {
  const navigate = useNavigate()
  // 触屏设备：Card 头部的切换控件下沉到卡片体内、分页精简（PRD V2.9）
  const isTouch = useIsTouchDevice()
  const [searchParams, setSearchParams] = useSearchParams()
  /** 折线点某一天跳转过来时是那一天；直接从工作台卡片进来为空 */
  const [picked, setPicked] = useState<Dayjs | null>(() => parseDateParam(searchParams.get('date')))
  // 点某一天进来的默认只看那一天；否则默认看整月
  const [dayOnly, setDayOnly] = useState(picked !== null)
  /** 锚点日期：决定看哪个月 */
  const [anchor, setAnchor] = useState<Dayjs>(() => picked ?? dayjs())
  const [coachId, setCoachId] = useState<number | undefined>(() => idParam(searchParams.get('coachId')))
  const [data, setData] = useState<MonthRenewalOverview | null>(null)
  const [loading, setLoading] = useState(true)
  const [range, setRange] = useState<RangeKey>('month')
  const chartRef = useRef<ReactECharts>(null)

  const load = useCallback(() => {
    let alive = true
    setLoading(true)
    dashboardApi
      .monthRenewals({ date: anchor.format('YYYY-MM-DD'), coachId })
      .then((d) => alive && setData(d))
      .catch(() => undefined)
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [anchor, coachId])

  // 进入时读一次地址栏参数，随后清掉：之后的月份/教练切换不再写回地址栏
  useEffect(() => {
    if (searchParams.size > 0) setSearchParams({}, { replace: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    load()
  }, [load])

  /** 折线点某一天：明细切到那一天；点到的日期在别的月份时顺带切到那个月 */
  const pickDay = useCallback((date: string) => {
    const d = dayjs(date)
    setPicked(d)
    setDayOnly(true)
    setAnchor((prev) => (prev.isSame(d, 'month') ? prev : d))
  }, [])

  // 折线图点击：走 zrender 的点击，点在折线旁边的空白处也能换算出最近的日期
  const dateCount = chartPoints(data, range).length
  const datesRef = useRef<string[]>([])
  const pickRef = useRef(pickDay)
  useEffect(() => {
    datesRef.current = chartPoints(data, range).map((t) => t.date)
    pickRef.current = pickDay
  })
  useEffect(() => {
    const chart = chartRef.current?.getEchartsInstance()
    if (!chart) return
    const handler = (e: { offsetX: number; offsetY: number }) => {
      if (!chart.containPixel('grid', [e.offsetX, e.offsetY])) return
      const raw = chart.convertFromPixel({ xAxisIndex: 0 }, e.offsetX)
      if (typeof raw !== 'number' || !Number.isFinite(raw)) return
      const list = datesRef.current
      const idx = Math.min(list.length - 1, Math.max(0, Math.round(raw)))
      if (list[idx]) pickRef.current(list[idx])
    }
    const zr = chart.getZr()
    zr.on('click', handler)
    return () => {
      zr.off('click', handler)
    }
  }, [dateCount])

  const chartData = chartPoints(data, range)

  // 深浅色（v2.0.0，PRD 5.1）：深色下坐标轴用浅色文字与暗色分隔线
  const axisTheme = chartAxisTheme(useThemeStore((s) => s.mode))

  const chartOption = {
    tooltip: {
      trigger: 'axis' as const,
      valueFormatter: (v: number) => fmtMoney(Number(v)),
    },
    grid: { left: 56, right: 16, top: 20, bottom: 24 },
    xAxis: { type: 'category' as const, data: chartData.map((t) => t.date.slice(5)), ...axisTheme },
    yAxis: {
      ...axisTheme,
      type: 'value' as const,
      // 主题色先铺开、axisLabel 键级合并——整键展开会丢掉「万」格式化（与工作台续费图同一写法）
      axisLabel: { formatter: (v: number) => (v >= 10000 ? `${v / 10000}万` : v), ...(axisTheme.axisLabel ?? {}) },
    },
    series: [
      {
        name: '续费金额',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#D48806' },
        data: chartData.map((t) => t.amount),
      },
    ],
  }

  const columns: ColumnsType<MonthRenewalRecord> = [
    { title: '续费时间', dataIndex: 'renewTime', width: 160, render: fmtDateTime },
    { title: '学员姓名', dataIndex: 'studentName', width: 100, render: (v: string) => <Text strong>{v}</Text> },
    { title: '项目', dataIndex: 'project', width: 95 },
    { title: '所属教练', dataIndex: 'coachName', width: 110, ellipsis: true, render: (v: string | null) => v ?? '-' },
    {
      title: '卡类型', dataIndex: 'unlimited', width: 95,
      render: (u: boolean) => (u ? <Tag color="purple">不限次</Tag> : <Tag color="blue">限次</Tag>),
    },
    { title: '续费金额', dataIndex: 'price', width: 110, render: (v: number) => fmtMoney(Number(v)) },
    {
      title: '续费课时', dataIndex: 'lessonCount', width: 95,
      render: (v: number, r) => (r.unlimited ? '—' : `+${v} 课时`),
    },
    { title: '新到期时间', dataIndex: 'expireDate', width: 110, render: (v: string | null) => (v ? fmtDate(v) : '-') },
    { title: '操作人', dataIndex: 'operatorName', width: 90, render: (v: string | null) => v ?? '-' },
    { title: '备注', dataIndex: 'remark', ellipsis: true, render: (v: string) => v || '-' },
  ]

  const records = data?.records ?? []
  const pickedText = picked?.format('YYYY-MM-DD') ?? ''
  const shown = dayOnly && picked ? records.filter((r) => r.renewTime.startsWith(pickedText)) : records

  // 看的不是当前月时，标题带上月份，免得把别的月份当成「本月」
  const period = data && data.month !== dayjs().format('YYYY-MM') ? data.month : '本月'
  const periodLabel = period === '本月' ? '本月' : `${period} `

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Card
        size="small"
        title={
          <Space>
            <Button type="text" size="small" icon={<ArrowLeftOutlined />} onClick={() => navigate('/')}>
              返回工作台
            </Button>
            <span>{periodLabel}续费详情{data?.month ? `（${data.month}）` : ''}</span>
            {coachId != null && (
              <Tag closable onClose={() => setCoachId(undefined)}>教练：{data?.coachName ?? `#${coachId}`}</Tag>
            )}
          </Space>
        }
        extra={<Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>}
      >
        <Row gutter={[12, 12]}>
          <Col xs={24} sm={8}>
            <Statistic
              title={`${periodLabel}续费金额`}
              value={data?.totalAmount ?? 0}
              formatter={(v) => fmtMoney(Number(v))}
            />
          </Col>
          <Col xs={12} sm={8}>
            <Statistic title={`${periodLabel}续费笔数`} value={data?.renewalCount ?? 0} suffix="笔" />
          </Col>
          <Col xs={12} sm={8}>
            <Statistic title={`${periodLabel}续费学员`} value={data?.studentCount ?? 0} suffix="人" />
          </Col>
        </Row>
      </Card>

      <Card
        title="续费金额折线图"
        loading={loading}
        extra={isTouch ? undefined : (
          <Radio.Group
            size="small"
            value={range}
            onChange={(e) => setRange(e.target.value as RangeKey)}
            optionType="button"
            buttonStyle="solid"
            options={DAY_OPTIONS}
          />
        )}
      >
        {/* 触屏设备切换控件下沉到卡片体内（标题 + Radio.Group 挤一行会截断标题，PRD V2.9） */}
        {isTouch && (
          <Radio.Group
            size="small"
            value={range}
            onChange={(e) => setRange(e.target.value as RangeKey)}
            optionType="button"
            buttonStyle="solid"
            options={DAY_OPTIONS}
            style={{ marginBottom: 8 }}
          />
        )}
        <ReactECharts ref={chartRef} option={chartOption} style={{ height: 280 }} notMerge />
        <Text type="secondary" style={{ fontSize: 12 }}>点击折线上的某一天，下方明细切到那一天</Text>
      </Card>

      <Card
        title={dayOnly && picked ? `${picked.format('M月D日')}续费学员` : `${period}续费学员`}
        extra={!isTouch && (
          <Space>
            <Radio.Group
              size="small"
              value={dayOnly && picked ? 'day' : 'month'}
              onChange={(e) => setDayOnly(e.target.value === 'day')}
              optionType="button"
              buttonStyle="solid"
              options={[
                { label: '当日', value: 'day' },
                { label: '当月', value: 'month' },
              ]}
            />
            <Text type="secondary">共 {shown.length} 条记录</Text>
          </Space>
        )}
      >
        {isTouch && (
          <Space style={{ marginBottom: 8 }} wrap>
            <Radio.Group
              size="small"
              value={dayOnly && picked ? 'day' : 'month'}
              onChange={(e) => setDayOnly(e.target.value === 'day')}
              optionType="button"
              buttonStyle="solid"
              options={[
                { label: '当日', value: 'day' },
                { label: '当月', value: 'month' },
              ]}
            />
            <Text type="secondary">共 {shown.length} 条记录</Text>
          </Space>
        )}
        <Table
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={shown}
          pagination={{ pageSize: 20, showSizeChanger: !isTouch, showTotal: isTouch ? undefined : (t) => `共 ${t} 条`, simple: isTouch || undefined }}
          locale={{ emptyText: dayOnly && picked ? `${pickedText} 暂无续费记录` : '该月暂无续费记录' }}
          scroll={{ x: 1100 }}
        />
      </Card>
    </Space>
  )
}
