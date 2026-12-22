/** 工作台看板（PRD FR-02 / 4.2）。
 *  管理侧（超管/分馆长）：指标卡 + 消课趋势（近 30 / 60 / 90 天可切换）+ 预警名单 + 续费金额趋势（30 / 60 / 90 天可切换）。
 *  教练：今日消课人次 + 今日 / 明日课程提醒（课程类型、时间、学员数）+ 签到数量趋势折线图。
 *  v1.5.0：上课时间前面带周几；今日 / 明日课程整行可点，进入课程详情；教练新增「我的课表」（与分馆账号排课页的课表同一套排版）。
 *  v1.4.0：两张折线图点某一天，直接跳到那一天的消课记录 / 续费详情；消课趋势补上 30 / 60 / 90 天切换（教练同样可切）；
 *  预警名单覆盖三档（已到期 / 临到期 / 课时少·无课时），与「预警学员数」和学员管理同一口径 */
import { useEffect, useRef, useState, type RefObject } from 'react'
import { Button, Card, Col, Empty, Radio, Row, Statistic, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import type { ECharts } from 'echarts'
import ReactECharts from 'echarts-for-react'
import {
  CheckCircleOutlined, TeamOutlined, WarningOutlined, PayCircleOutlined,
} from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { dashboardApi, scheduleApi } from '@/api/system'
import { alertRowStyle } from '@/utils/alert'
import { NO_COACH_COLOR, hasNoCoach } from '@/utils/constants'
import { fmtMoney } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import { useAuthStore } from '@/stores/auth'
import { useConfigStore } from '@/stores/config'
import { useThemeStore, type ThemeMode } from '@/stores/theme'
import { chartAxisTheme } from '@/utils/theme'
import Timetable from '@/components/Timetable'
import { WEEKDAY_NAMES, type DashboardSummary, type Timetable as TimetableData } from '@/types'

const { Text } = Typography

type Days = 30 | 60 | 90

const DAY_OPTIONS = [
  { label: '近 30 天', value: 30 },
  { label: '近 60 天', value: 60 },
  { label: '近 90 天', value: 90 },
]

/**
 * 折线图点某一天：把点击位置换算成最接近的横轴下标再回调日期。
 * 走 zrender 的点击而不是 series 的 click——后者只有点中线段/圆点才触发，点在折线旁边的空白处没反应，很难点中。
 */
function useChartDayClick(
  ref: RefObject<ReactECharts | null>,
  dates: string[],
  onPick: (date: string) => void,
): void {
  const datesRef = useRef(dates)
  const pickRef = useRef(onPick)
  useEffect(() => {
    datesRef.current = dates
    pickRef.current = onPick
  })

  useEffect(() => {
    const chart: ECharts | undefined = ref.current?.getEchartsInstance()
    if (!chart) return
    const handler = (e: { offsetX: number; offsetY: number }) => {
      // 只响应绘图区内的点击（图例、坐标轴文字上的点击不跳转）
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
  }, [ref, dates.length])
}

/** v2.0.0 视觉（PRD 5.1）：指标卡的彩色图标徽章（浅底圆角块），与侧边菜单徽章同一套配色语言；
 *  深色模式下浅彩底换成主色 18% 半透明（浅彩底在暗背景上刺眼），字色不变 */
function statChip(mode: ThemeMode, lightBg: string, fg: string, icon: React.ReactNode) {
  return (
    <span className="stat-chip" style={{ background: mode === 'dark' ? `${fg}2E` : lightBg, color: fg }}>
      {icon}
    </span>
  )
}

type ScheduleItem = NonNullable<DashboardSummary['todaySchedule']>[number]

/** 一天的课程提醒列表（教练工作台）。整行可点，进入这一节课的课程详情（v1.5.0） */
function ScheduleCard(props: { title: string; list: DashboardSummary['todaySchedule'] | undefined; emptyText: string }) {
  const navigate = useNavigate()
  const list = props.list ?? []
  const open = (c: ScheduleItem) => navigate(`/schedule/class/${c.classId}?date=${c.date}`)
  return (
    <Card
      title={`${props.title}（${list.length} 节）`}
      styles={{ body: { paddingTop: list.length ? 0 : 12 } }}
      extra={<Button type="link" size="small" onClick={() => navigate('/schedule')}>去排课</Button>}
    >
      {list.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={props.emptyText} style={{ padding: '12px 0' }} />
      ) : (
        list.map((c) => (
          <div
            key={`${c.classId}-${c.date}`}
            role="button"
            tabIndex={0}
            style={{ display: 'flex', alignItems: 'center', gap: 8, padding: '8px 0', borderBottom: '1px solid #f0f0f0', cursor: 'pointer' }}
            onClick={() => open(c)}
            onKeyDown={(e) => { if (e.key === 'Enter') open(c) }}
          >
            {/* 上课时间前面带周几（V5.0 需求文档） */}
            <Text strong style={{ flex: 'none' }}>
              {WEEKDAY_NAMES[c.weekday]} {c.startTime}–{c.endTime}
            </Text>
            <Tag color="blue" style={{ marginRight: 0 }}>{c.project}</Tag>
            <Text type="secondary" style={{ marginLeft: 'auto', flex: 'none' }}>{c.studentCount} 名学员 ›</Text>
          </div>
        ))
      )}
    </Card>
  )
}

/** 教练工作台「我的课表」（v1.5.0）：本人每周的班级，排版与分馆账号排课页的课表一致 */
function CoachTimetable() {
  const navigate = useNavigate()
  const narrow = useIsMobile()
  const [data, setData] = useState<TimetableData | null>(null)
  const [loading, setLoading] = useState(true)
  useEffect(() => {
    scheduleApi.timetable().then(setData).catch(() => undefined).finally(() => setLoading(false))
  }, [])
  return (
    <Card
      title="我的课表"
      extra={<Button type="link" size="small" onClick={() => navigate('/schedule')}>去排课</Button>}
      // 手机上收窄卡片内边距，七列课表才放得下、不用横向滑动
      styles={narrow ? { body: { padding: '12px 8px' } } : undefined}
    >
      <Timetable
        data={data}
        loading={loading}
        emptyText="这一周没有排课"
        onSelect={(cell, date) => navigate(`/schedule/class/${cell.classId}?date=${date}`)}
      />
      <Text type="secondary" style={{ fontSize: 12 }}>点格子查看课程详情（学员姓名、上课时间、课程类型）</Text>
    </Card>
  )
}

type AlertRow = DashboardSummary['alertList'][number]

export default function Dashboard() {
  const role = useAuthStore((s) => s.user?.role)
  // v1.7.1 分馆长兼任教练：绑定了教练档案的管理账号，在管理卡片之外追加今日/明日课程与我的课表（视角取并集）
  const hasCoachProfile = useAuthStore((s) => !!s.user?.coachId)
  const navigate = useNavigate()
  const isMobile = useIsMobile()
  const threshold = useConfigStore((s) => s.threshold)
  // 深浅色（v2.0.0，PRD 5.1）：指标徽章底色与折线图坐标轴配色跟随
  const mode = useThemeStore((s) => s.mode)
  const axisTheme = chartAxisTheme(mode)
  const [data, setData] = useState<DashboardSummary | null>(null)
  const [loading, setLoading] = useState(true)
  const [renewalDays, setRenewalDays] = useState<Days>(30)
  // 教练页原本固定看近三个月，默认保持 90 天；管理侧（含兼教分馆长）默认近 30 天
  const [trendDays, setTrendDays] = useState<Days>(() => (role === 'COACH' ? 90 : 30))
  const trendRef = useRef<ReactECharts>(null)
  const renewalRef = useRef<ReactECharts>(null)

  useEffect(() => {
    let alive = true
    dashboardApi
      .summary()
      .then((d) => alive && setData(d))
      .catch(() => undefined)
      .finally(() => alive && setLoading(false))
    // 每 30 秒自动刷新（PRD 4.2 验收要点）
    const timer = setInterval(() => {
      dashboardApi.summary().then((d) => alive && setData(d)).catch(() => undefined)
    }, 30_000)
    return () => { alive = false; clearInterval(timer) }
  }, [])

  // 消课、签到趋势：接口一次返回近 90 天，界面按 30 / 60 / 90 天截取
  const trendPoints = (data?.trend ?? []).slice(-trendDays)
  // 续费金额趋势：同样按 30 / 60 / 90 天截取
  const renewalPoints = (data?.renewalTrend ?? []).slice(-renewalDays)

  // 点折线上的某一天 → 跳到那一天的消课记录 / 续费详情（v1.4.0）
  useChartDayClick(trendRef, trendPoints.map((t) => t.date), (date) => navigate(`/records?date=${date}`))
  useChartDayClick(renewalRef, renewalPoints.map((t) => t.date), (date) => navigate(`/dashboard/renewals?date=${date}`))

  const trendOption = {
    tooltip: { trigger: 'axis' as const },
    grid: { left: 40, right: 16, top: 20, bottom: 24 },
    xAxis: { type: 'category' as const, data: trendPoints.map((t) => t.date.slice(5)), ...axisTheme },
    yAxis: { type: 'value' as const, minInterval: 1, ...axisTheme },
    series: [
      {
        name: '签到数量',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#4F6BED' },
        data: trendPoints.map((t) => t.count),
      },
    ],
  }

  const renewalOption = {
    tooltip: {
      trigger: 'axis' as const,
      valueFormatter: (v: number) => fmtMoney(Number(v)),
    },
    grid: { left: 56, right: 16, top: 20, bottom: 24 },
    xAxis: { type: 'category' as const, data: renewalPoints.map((t) => t.date.slice(5)), ...axisTheme },
    // 注意合并顺序：主题色先铺开，axisLabel 键级合并——整键展开会丢掉金额的「万」格式化
    yAxis: {
      ...axisTheme,
      type: 'value' as const,
      axisLabel: { formatter: (v: number) => (v >= 10000 ? `${v / 10000}万` : v), ...(axisTheme.axisLabel ?? {}) },
    },
    series: [
      {
        name: '续费金额',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#E4A11B' },
        data: renewalPoints.map((t) => t.amount),
      },
    ],
  }

  const alertColumns: ColumnsType<AlertRow> = [
    {
      // 教练账号被删除后释放出来的学员没有所属教练，姓名标蓝色（v1.4.0）
      title: '姓名', dataIndex: 'name', width: 90,
      render: (v: string, r) => <Text strong style={hasNoCoach(r) ? { color: NO_COACH_COLOR } : undefined}>{v}</Text>,
    },
    { title: '项目', dataIndex: 'project', width: 90 },
    {
      title: '剩余课时', dataIndex: 'lessonCount', width: 85,
      render: (v: number, r) => (r.unlimited ? <Tag color="purple">不限次</Tag> : v),
    },
    { title: '到期时间', dataIndex: 'expireDate', width: 105 },
    {
      title: '预警', key: 'alert', width: 150,
      render: (_, r) => {
        const tags: React.ReactNode[] = []
        if (r.expired) tags.push(<Tag key="exp" color="red">已到期 {Math.abs(r.daysLeft)} 天</Tag>)
        else if (r.nearExpire) tags.push(<Tag key="near" color="volcano">临到期 {r.daysLeft} 天</Tag>)
        if (!r.unlimited && r.lessonCount <= 0) tags.push(<Tag key="none">无课时</Tag>)
        else if (r.lowLesson) tags.push(<Tag key="low" color="orange">课时少</Tag>)
        return tags.length ? tags : '-'
      },
    },
  ]

  // 纯教练账号（不含兼教的分馆长）：整页用教练视角，不显示馆级经营指标
  if (role === 'COACH') {
    return (
      <div>
        <Row gutter={[12, 12]}>
          <Col xs={24} md={12}>
            <Card loading={loading} className="card-lift" style={{ cursor: 'pointer' }} onClick={() => navigate('/records')}>
              <Statistic title="今日消课人次" value={data?.todayConsumption ?? 0} prefix={statChip(mode, '#EAEFFE', '#4F6BED', <CheckCircleOutlined />)} />
            </Card>
          </Col>
        </Row>

        {/* 今日 / 明日上课提醒：周几、时间、课程类型、学员数；整行可点进课程详情（数据来自「排课」） */}
        <Row gutter={12} style={{ marginTop: 12 }}>
          <Col xs={24} lg={12}>
            <ScheduleCard title="今日课程" list={data?.todaySchedule} emptyText="今天没有排课" />
          </Col>
          <Col xs={24} lg={12}>
            <ScheduleCard title="明日课程" list={data?.tomorrowSchedule} emptyText="明天没有排课" />
          </Col>
        </Row>

        <Row gutter={12} style={{ marginTop: 12 }}>
          <Col xs={24}>
            <CoachTimetable />
          </Col>
        </Row>

        <Row gutter={12} style={{ marginTop: 12 }}>
          <Col xs={24}>
            <Card
              title="签到数量趋势"
              extra={(
                <Radio.Group
                  size="small"
                  value={trendDays}
                  onChange={(e) => setTrendDays(e.target.value)}
                  optionType="button"
                  buttonStyle="solid"
                  options={DAY_OPTIONS}
                />
              )}
            >
              <ReactECharts ref={trendRef} option={trendOption} style={{ height: 280 }} notMerge />
              <Text type="secondary" style={{ fontSize: 12 }}>点击折线上的某一天，查看当天的消课记录</Text>
            </Card>
          </Col>
        </Row>
      </div>
    )
  }

  const alertList = data?.alertList ?? []
  const alertTotal = data?.alertStudents ?? 0

  return (
    <div>
      {/* 四个统计卡片均可点击直达对应明细，界面样式保持不变（v1.3.0） */}
        <Row gutter={[12, 12]}>
          <Col xs={12} md={6}>
            <Card loading={loading} className="card-lift" style={{ cursor: 'pointer' }} onClick={() => navigate('/records')}>
              <Statistic title="今日消课人次" value={data?.todayConsumption ?? 0} prefix={statChip(mode, '#EAEFFE', '#4F6BED', <CheckCircleOutlined />)} />
            </Card>
          </Col>
          <Col xs={12} md={6}>
            <Card loading={loading} className="card-lift" style={{ cursor: 'pointer' }} onClick={() => navigate('/students')}>
              <Statistic title="在册学员数" value={data?.totalStudents ?? 0} prefix={statChip(mode, '#E4F6EC', '#22A05E', <TeamOutlined />)} />
            </Card>
          </Col>
          <Col xs={12} md={6}>
            <Card loading={loading} className="card-lift" style={{ cursor: 'pointer' }} onClick={() => navigate('/students?alertOnly=1')}>
              <Statistic title="预警学员数" value={alertTotal} prefix={statChip(mode, '#FEF1E0', '#F08A1D', <WarningOutlined />)} />
            </Card>
          </Col>
          <Col xs={12} md={6}>
            <Card loading={loading} className="card-lift" style={{ cursor: 'pointer' }} onClick={() => navigate('/dashboard/renewals')}>
              <Statistic title="本月续费金额" value={data?.monthRenewalAmount ?? 0} prefix={statChip(mode, '#FFF8E0', '#E4A11B', <PayCircleOutlined />)} formatter={(v) => fmtMoney(Number(v))} />
            </Card>
          </Col>
        </Row>

      {/* v1.7.1 分馆长兼任教练：管理卡片之外追加今日/明日课程与我的课表（入口形态=并集，PRD 4.2） */}
      {hasCoachProfile && (
        <>
          <Row gutter={12} style={{ marginTop: 12 }}>
            <Col xs={24} lg={12}>
              <ScheduleCard title="今日课程" list={data?.todaySchedule} emptyText="今天没有排课" />
            </Col>
            <Col xs={24} lg={12}>
              <ScheduleCard title="明日课程" list={data?.tomorrowSchedule} emptyText="明天没有排课" />
            </Col>
          </Row>
          <Row gutter={12} style={{ marginTop: 12 }}>
            <Col xs={24}>
              <CoachTimetable />
            </Col>
          </Row>
        </>
      )}

      <Row gutter={12} style={{ marginTop: 12 }}>
        <Col xs={24} lg={14}>
          <Card
            title="消课趋势"
            extra={(
              <Radio.Group
                size="small"
                value={trendDays}
                onChange={(e) => setTrendDays(e.target.value)}
                optionType="button"
                buttonStyle="solid"
                options={DAY_OPTIONS}
              />
            )}
          >
            <ReactECharts ref={trendRef} option={trendOption} style={{ height: 280 }} notMerge />
            <Text type="secondary" style={{ fontSize: 12 }}>点击折线上的某一天，查看当天的消课记录</Text>
          </Card>
        </Col>
        <Col xs={24} lg={10}>
          <Card
            // 阈值取服务端配置，与学员管理的预警着色同一口径
            title={`预警名单（课时 ≤${threshold.lowLessonThreshold} / ${threshold.nearExpireDays} 天内到期 / 已到期）`}
            styles={{ body: { paddingTop: 0 } }}
            extra={(
              <Button type="link" size="small" onClick={() => navigate('/students?alertOnly=1')}>
                {alertTotal > alertList.length ? `查看全部 ${alertTotal} 名` : '查看全部'}
              </Button>
            )}
          >
            <Table
              rowKey="studentId"
              size="small"
              loading={loading}
              columns={alertColumns}
              dataSource={alertList}
              pagination={false}
              // 手机窄屏才横向滚动：桌面下卡片宽度也够用，加横向滚动反而多出一条滚动条
              scroll={isMobile ? { x: 620, y: 280 } : { y: 280 }}
              locale={{ emptyText: '暂无预警学员' }}
              onRow={(r) => ({
                style: {
                  cursor: 'pointer',
                  ...alertRowStyle(
                    { lowLesson: Boolean(r.lowLesson), nearExpire: Boolean(r.nearExpire), expired: Boolean(r.expired) },
                    r.lessonCount,
                    r.unlimited,
                  ),
                },
                onClick: () => navigate('/students?alertOnly=1'),
              })}
            />
            <Text type="secondary" style={{ fontSize: 12 }}>
              数据每 30 秒自动刷新；点「查看全部」进入学员管理的预警名单
            </Text>
          </Card>
        </Col>
      </Row>

      {/* 续费金额折线图（v1.2.0）：30 / 60 / 90 天切换 */}
      <Row gutter={12} style={{ marginTop: 12 }}>
        <Col xs={24}>
          <Card
            title="续费金额趋势"
            extra={
              <Radio.Group
                size="small"
                value={renewalDays}
                onChange={(e) => setRenewalDays(e.target.value)}
                optionType="button"
                buttonStyle="solid"
                options={DAY_OPTIONS}
              />
            }
          >
            <ReactECharts ref={renewalRef} option={renewalOption} style={{ height: 280 }} notMerge />
            <Text type="secondary" style={{ fontSize: 12 }}>点击折线上的某一天，查看那一天的续费详情</Text>
          </Card>
        </Col>
      </Row>
    </div>
  )
}
