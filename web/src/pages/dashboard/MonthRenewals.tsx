/** 本月续费详情（v1.3.0，工作台第 4 张卡「本月续费金额」点击进入）：
 *  展示续费金额折线图（默认本月每日，可切近 30 / 60 / 90 天）与当月续费学员明细。 */
import { useEffect, useState } from 'react'
import { Button, Card, Col, Radio, Row, Space, Statistic, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { ArrowLeftOutlined, ReloadOutlined } from '@ant-design/icons'
import ReactECharts from 'echarts-for-react'
import { useNavigate } from 'react-router-dom'
import { dashboardApi } from '@/api/system'
import { fmtDate, fmtDateTime, fmtMoney } from '@/utils/format'
import type { MonthRenewalOverview, MonthRenewalRecord } from '@/types'

const { Text } = Typography

type RangeKey = 'month' | 30 | 60 | 90

export default function MonthRenewals() {
  const navigate = useNavigate()
  const [data, setData] = useState<MonthRenewalOverview | null>(null)
  const [loading, setLoading] = useState(true)
  const [range, setRange] = useState<RangeKey>('month')

  const load = () => {
    setLoading(true)
    dashboardApi
      .monthRenewals()
      .then(setData)
      .catch(() => undefined)
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
  }, [])

  const chartPoints = range === 'month'
    ? (data?.monthDailyTrend ?? [])
    : (data?.renewalTrend ?? []).slice(-range)

  const chartOption = {
    tooltip: {
      trigger: 'axis' as const,
      valueFormatter: (v: number) => fmtMoney(Number(v)),
    },
    grid: { left: 56, right: 16, top: 20, bottom: 24 },
    xAxis: { type: 'category' as const, data: chartPoints.map((t) => t.date.slice(5)) },
    yAxis: {
      type: 'value' as const,
      axisLabel: { formatter: (v: number) => (v >= 10000 ? `${v / 10000}万` : v) },
    },
    series: [
      {
        name: '续费金额',
        type: 'line' as const,
        smooth: true,
        areaStyle: { opacity: 0.15 },
        itemStyle: { color: '#D48806' },
        data: chartPoints.map((t) => t.amount),
      },
    ],
  }

  const columns: ColumnsType<MonthRenewalRecord> = [
    { title: '续费时间', dataIndex: 'renewTime', width: 160, render: fmtDateTime },
    { title: '学员姓名', dataIndex: 'studentName', width: 100, render: (v: string) => <Text strong>{v}</Text> },
    { title: '项目', dataIndex: 'project', width: 95 },
    { title: '所属教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '-' },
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

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Card
        size="small"
        title={
          <Space>
            <Button type="text" size="small" icon={<ArrowLeftOutlined />} onClick={() => navigate('/')}>
              返回工作台
            </Button>
            <span>本月续费详情{data?.month ? `（${data.month}）` : ''}</span>
          </Space>
        }
        extra={<Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>}
      >
        <Row gutter={[16, 16]}>
          <Col xs={24} sm={8}>
            <Statistic
              title="本月续费金额"
              value={data?.totalAmount ?? 0}
              formatter={(v) => fmtMoney(Number(v))}
            />
          </Col>
          <Col xs={12} sm={8}>
            <Statistic title="本月续费笔数" value={data?.renewalCount ?? 0} suffix="笔" />
          </Col>
          <Col xs={12} sm={8}>
            <Statistic title="本月续费学员" value={data?.studentCount ?? 0} suffix="人" />
          </Col>
        </Row>
      </Card>

      <Card
        title="续费金额折线图"
        loading={loading}
        extra={
          <Radio.Group
            size="small"
            value={range}
            onChange={(e) => setRange(e.target.value as RangeKey)}
            optionType="button"
            buttonStyle="solid"
            options={[
              { label: '本月每日', value: 'month' },
              { label: '近 30 天', value: 30 },
              { label: '近 60 天', value: 60 },
              { label: '近 90 天', value: 90 },
            ]}
          />
        }
      >
        <ReactECharts option={chartOption} style={{ height: 280 }} notMerge />
      </Card>

      <Card
        title="当月续费学员"
        extra={<Text type="secondary">共 {data?.records.length ?? 0} 条记录</Text>}
      >
        <Table
          rowKey="id"
          size="middle"
          loading={loading}
          columns={columns}
          dataSource={data?.records ?? []}
          pagination={{ pageSize: 20, showSizeChanger: true, showTotal: (t) => `共 ${t} 条` }}
          locale={{ emptyText: '本月暂无续费记录' }}
          scroll={{ x: 1050 }}
        />
      </Card>
    </Space>
  )
}
