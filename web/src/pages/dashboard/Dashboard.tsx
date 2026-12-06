/** 工作台看板（PRD FR-02 / 4.2）：指标卡 + 30 天趋势 + 到期预警名单 */
import { useEffect, useState } from 'react'
import { Card, Col, Row, Statistic, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import ReactECharts from 'echarts-for-react'
import {
  CheckCircleOutlined, TeamOutlined, WarningOutlined, PayCircleOutlined,
} from '@ant-design/icons'
import { dashboardApi } from '@/api/system'
import { fmtMoney } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import { useAuthStore } from '@/stores/auth'
import type { DashboardSummary } from '@/types'

const { Text } = Typography

export default function Dashboard() {
  const role = useAuthStore((s) => s.user?.role)
  const isStaff = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  const isMobile = useIsMobile()
  const [data, setData] = useState<DashboardSummary | null>(null)
  const [loading, setLoading] = useState(true)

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
        name: '消课人次',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#0066D6' },
        data: data?.trend.map((t) => t.count) ?? [],
      },
    ],
  }

  const expireColumns: ColumnsType<DashboardSummary['expiringList'][number]> = [
    { title: '姓名', dataIndex: 'name', width: 90 },
    { title: '项目', dataIndex: 'project', width: 90 },
    { title: '剩余课时', dataIndex: 'lessonCount', width: 85 },
    { title: '到期时间', dataIndex: 'expireDate', width: 105 },
    {
      title: '剩余天数', dataIndex: 'daysLeft', width: 95,
      render: (d: number) => (d < 0 ? <Tag color="red">已到期 {Math.abs(d)} 天</Tag> : <Tag color="volcano">{d} 天</Tag>),
    },
  ]

  return (
    <div>
      <Row gutter={[16, 16]}>
        <Col xs={12} md={6}>
          <Card loading={loading}>
            <Statistic title="今日消课人次" value={data?.todayConsumption ?? 0} prefix={<CheckCircleOutlined />} />
          </Card>
        </Col>
        {isStaff && (
          <>
            <Col xs={12} md={6}>
              <Card loading={loading}>
                <Statistic title="在册学员数" value={data?.totalStudents ?? 0} prefix={<TeamOutlined />} />
              </Card>
            </Col>
            <Col xs={12} md={6}>
              <Card loading={loading}>
                <Statistic title="预警学员数" value={data?.alertStudents ?? 0} prefix={<WarningOutlined />} />
              </Card>
            </Col>
            <Col xs={12} md={6}>
              <Card loading={loading}>
                <Statistic title="本月续费金额" value={data?.monthRenewalAmount ?? 0} prefix={<PayCircleOutlined />} formatter={(v) => fmtMoney(Number(v))} />
              </Card>
            </Col>
          </>
        )}
      </Row>

      {isStaff && (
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
      )}
    </div>
  )
}
