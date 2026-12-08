/** 工作台看板（PRD FR-02 / 4.2）。
 *  管理侧（超管/分馆长）：指标卡 + 近 30 天消课趋势 + 到期预警名单 + 续费金额趋势（30 / 60 / 90 天可切换）。
 *  教练：今日消课人次 + 今日 / 明日课程提醒（课程类型、时间、学员数）+ 近三个月签到数量折线图 */
import { useEffect, useState } from 'react'
import { Button, Card, Col, Empty, Radio, Row, Statistic, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import ReactECharts from 'echarts-for-react'
import {
  CheckCircleOutlined, TeamOutlined, WarningOutlined, PayCircleOutlined,
} from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { dashboardApi } from '@/api/system'
import { fmtMoney } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import { useAuthStore } from '@/stores/auth'
import type { DashboardSummary } from '@/types'

const { Text } = Typography

/** 一天的课程提醒列表（教练工作台） */
function ScheduleCard(props: { title: string; list: DashboardSummary['todaySchedule'] | undefined; emptyText: string }) {
  const navigate = useNavigate()
  const list = props.list ?? []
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
            key={c.scheduleId}
            style={{ display: 'flex', alignItems: 'center', gap: 8, padding: '8px 0', borderBottom: '1px solid #f0f0f0' }}
          >
            <Text strong style={{ width: 96, flex: 'none' }}>
              {c.startTime}{c.endTime ? `–${c.endTime}` : ''}
            </Text>
            <Tag color="blue">{c.project}</Tag>
            <Text type="secondary">{c.studentCount} 名学员</Text>
          </div>
        ))
      )}
    </Card>
  )
}

export default function Dashboard() {
  const role = useAuthStore((s) => s.user?.role)
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  const coach = role === 'COACH'
  const navigate = useNavigate()
  const isMobile = useIsMobile()
  const [data, setData] = useState<DashboardSummary | null>(null)
  const [loading, setLoading] = useState(true)
  const [renewalDays, setRenewalDays] = useState<30 | 60 | 90>(30)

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

  const trendOption = {
    tooltip: { trigger: 'axis' as const },
    grid: { left: 40, right: 16, top: 20, bottom: 24 },
    xAxis: { type: 'category' as const, data: data?.trend.map((t) => t.date.slice(5)) ?? [] },
    yAxis: { type: 'value' as const, minInterval: 1 },
    series: [
      {
        name: '签到数量',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#0066D6' },
        data: data?.trend.map((t) => t.count) ?? [],
      },
    ],
  }

  // 续费金额趋势：接口一次返回近 90 天，界面按 30 / 60 / 90 天截取
  const renewalPoints = (data?.renewalTrend ?? []).slice(-renewalDays)
  const renewalOption = {
    tooltip: {
      trigger: 'axis' as const,
      valueFormatter: (v: number) => fmtMoney(Number(v)),
    },
    grid: { left: 56, right: 16, top: 20, bottom: 24 },
    xAxis: { type: 'category' as const, data: renewalPoints.map((t) => t.date.slice(5)) },
    yAxis: { type: 'value' as const, axisLabel: { formatter: (v: number) => (v >= 10000 ? `${v / 10000}万` : v) } },
    series: [
      {
        name: '续费金额',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#D48806' },
        data: renewalPoints.map((t) => t.amount),
      },
    ],
  }

  const expireColumns: ColumnsType<DashboardSummary['expiringList'][number]> = [
    { title: '姓名', dataIndex: 'name', width: 90 },
    { title: '项目', dataIndex: 'project', width: 90 },
    {
      title: '剩余课时', dataIndex: 'lessonCount', width: 85,
      render: (v: number, r) => (r.unlimited ? <Tag color="purple">不限次</Tag> : v),
    },
    { title: '到期时间', dataIndex: 'expireDate', width: 105 },
    {
      title: '剩余天数', dataIndex: 'daysLeft', width: 95,
      render: (d: number) => (d < 0 ? <Tag color="red">已到期 {Math.abs(d)} 天</Tag> : <Tag color="volcano">{d} 天</Tag>),
    },
  ]

  if (coach) {
    return (
      <div>
        <Row gutter={[16, 16]}>
          <Col xs={24} md={12}>
            <Card loading={loading} style={{ cursor: 'pointer' }} onClick={() => navigate('/records')}>
              <Statistic title="今日消课人次" value={data?.todayConsumption ?? 0} prefix={<CheckCircleOutlined />} />
            </Card>
          </Col>
        </Row>

        {/* 今日 / 明日上课提醒：课程类型、时间、学员数（数据来自「排课」） */}
        <Row gutter={16} style={{ marginTop: 16 }}>
          <Col xs={24} lg={12}>
            <ScheduleCard title="今日课程" list={data?.todaySchedule} emptyText="今天没有排课" />
          </Col>
          <Col xs={24} lg={12}>
            <ScheduleCard title="明日课程" list={data?.tomorrowSchedule} emptyText="明天没有排课" />
          </Col>
        </Row>

        <Row gutter={16} style={{ marginTop: 16 }}>
          <Col xs={24}>
            <Card title="近三个月签到数量">
              <ReactECharts option={trendOption} style={{ height: 280 }} notMerge />
            </Card>
          </Col>
        </Row>
      </div>
    )
  }

  return (
    <div>
      {/* 四个统计卡片均可点击直达对应明细，界面样式保持不变（v1.3.0） */}
      <Row gutter={[16, 16]}>
        <Col xs={12} md={6}>
          <Card loading={loading} style={{ cursor: 'pointer' }} onClick={() => navigate('/records')}>
            <Statistic title="今日消课人次" value={data?.todayConsumption ?? 0} prefix={<CheckCircleOutlined />} />
          </Card>
        </Col>
        {manager && (
          <>
            <Col xs={12} md={6}>
              <Card loading={loading} style={{ cursor: 'pointer' }} onClick={() => navigate('/students')}>
                <Statistic title="在册学员数" value={data?.totalStudents ?? 0} prefix={<TeamOutlined />} />
              </Card>
            </Col>
            <Col xs={12} md={6}>
              <Card loading={loading} style={{ cursor: 'pointer' }} onClick={() => navigate('/students?alertOnly=1')}>
                <Statistic title="预警学员数" value={data?.alertStudents ?? 0} prefix={<WarningOutlined />} />
              </Card>
            </Col>
            <Col xs={12} md={6}>
              <Card loading={loading} style={{ cursor: 'pointer' }} onClick={() => navigate('/dashboard/renewals')}>
                <Statistic title="本月续费金额" value={data?.monthRenewalAmount ?? 0} prefix={<PayCircleOutlined />} formatter={(v) => fmtMoney(Number(v))} />
              </Card>
            </Col>
          </>
        )}
      </Row>

      <Row gutter={16} style={{ marginTop: 16 }}>
        <Col xs={24} lg={14}>
          <Card title="近 30 天消课趋势">
            <ReactECharts option={trendOption} style={{ height: 280 }} notMerge />
          </Card>
        </Col>
        <Col xs={24} lg={10}>
          <Card title="到期预警名单（7 天内到期 + 已到期）" styles={{ body: { paddingTop: 0 } }}>
            <Table
              rowKey="studentId"
              size="small"
              loading={loading}
              columns={expireColumns}
              dataSource={data?.expiringList ?? []}
              pagination={false}
              // 手机窄屏才横向滚动：桌面下卡片宽度也够用，加横向滚动反而多出一条滚动条
              scroll={isMobile ? { x: 470, y: 240 } : { y: 240 }}
              locale={{ emptyText: '暂无到期预警' }}
            />
            <Text type="secondary" style={{ fontSize: 12 }}>数据每 30 秒自动刷新</Text>
          </Card>
        </Col>
      </Row>

      {/* 续费金额折线图（v1.2.0）：30 / 60 / 90 天切换 */}
      <Row gutter={16} style={{ marginTop: 16 }}>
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
                options={[
                  { label: '近 30 天', value: 30 },
                  { label: '近 60 天', value: 60 },
                  { label: '近 90 天', value: 90 },
                ]}
              />
            }
          >
            <ReactECharts option={renewalOption} style={{ height: 280 }} notMerge />
          </Card>
        </Col>
      </Row>
    </div>
  )
}
