/** 汇总报表（PRD FR-10 / 4.9）：消课汇总 / 续费汇总 / 学员活跃度 / 预警名单。
 *  v1.2.0 补齐后端 /reports/* 接口（此前点「查询当前区间」报「系统异常」），进入页面即按默认区间加载 */
import { useEffect, useState } from 'react'
import { Button, DatePicker, Radio, Space, Table, Tabs, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import dayjs, { Dayjs } from 'dayjs'
import { reportApi } from '@/api/system'
import { studentApi } from '@/api/students'
import { fmtMoney } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import type {
  ActiveStudentRow, ConsumptionReportRow, RenewalReportRow, Student,
} from '@/types'

const { Text } = Typography

export default function Reports() {
  const [start, setStart] = useState<Dayjs>(dayjs().startOf('month'))
  const [end, setEnd] = useState<Dayjs>(dayjs())
  const [groupBy, setGroupBy] = useState<'project' | 'coach'>('project')
  const [consumeRows, setConsumeRows] = useState<ConsumptionReportRow[]>([])
  const [renewRows, setRenewRows] = useState<RenewalReportRow[]>([])
  const [activeRows, setActiveRows] = useState<ActiveStudentRow[]>([])
  const [alertStudents, setAlertStudents] = useState<Student[]>([])
  const [loading, setLoading] = useState(false)
  // 手机窄屏收窄日期选择器：起止日期加「至」能排进一行，不会折成「至」孤悬行尾
  const isMobile = useIsMobile()
  const datePickerStyle = isMobile ? { width: 128 } : undefined

  const load = async () => {
    setLoading(true)
    const s = start.format('YYYY-MM-DD')
    const e = end.format('YYYY-MM-DD')
    try {
      const [consume, renew, active, alert] = await Promise.all([
        reportApi.consumption(s, e, groupBy),
        reportApi.renewal(s, e),
        reportApi.active(s, e),
        studentApi.listAll({ alertOnly: true }),
      ])
      setConsumeRows(consume)
      setRenewRows(renew)
      setActiveRows(active)
      setAlertStudents(alert)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  // 进入页面即加载一次：默认区间是本月至今
  useEffect(() => {
    load()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  // 日期区间：宽屏放卡片标题右侧，手机窄屏换到标题下方（由 PageCard 切换）
  const rangePicker = (
    <>
      <DatePicker style={datePickerStyle} value={start} onChange={(v) => v && setStart(v)} format="YYYY-MM-DD" />
      <Text>至</Text>
      <DatePicker style={datePickerStyle} value={end} onChange={(v) => v && setEnd(v)} format="YYYY-MM-DD" />
    </>
  )

  const consumeColumns: ColumnsType<ConsumptionReportRow> = [
    { title: groupBy === 'project' ? '项目' : '教练', dataIndex: 'dimension' },
    { title: '消课人次', dataIndex: 'count' },
    { title: '消课总课时', dataIndex: 'lessonTotal' },
  ]

  const renewColumns: ColumnsType<RenewalReportRow> = [
    { title: '月份', dataIndex: 'month' },
    { title: '续费笔数', dataIndex: 'count' },
    { title: '续费金额合计', dataIndex: 'amount', render: fmtMoney },
    { title: '新增课时合计', dataIndex: 'lessonTotal', render: (v: number) => `+${v}` },
  ]

  const activeColumns: ColumnsType<ActiveStudentRow> = [
    { title: '学员', dataIndex: 'name' },
    { title: '项目', dataIndex: 'project' },
    { title: '累计消课次数', dataIndex: 'consumeCount' },
    { title: '最近一次上课', dataIndex: 'lastConsumeTime', render: (v: string | null) => (v ? dayjs(v).format('YYYY-MM-DD') : '-') },
  ]

  const alertColumns: ColumnsType<Student> = [
    { title: '姓名', dataIndex: 'name' },
    { title: '项目', dataIndex: 'project' },
    {
      title: '剩余课时', dataIndex: 'lessonCount',
      render: (v: number, r) => (r.unlimited ? '不限次' : v),
    },
    { title: '到期时间', dataIndex: 'expireDate' },
  ]

  return (
    <PageCard title="汇总报表" tools={rangePicker}>
      <Tabs
        defaultActiveKey="consume"
        items={[
          {
            key: 'consume',
            label: '消课汇总',
            children: (
              <Space direction="vertical" style={{ width: '100%' }}>
                <Radio.Group
                  value={groupBy}
                  onChange={(e) => setGroupBy(e.target.value)}
                  options={[{ label: '按项目', value: 'project' }, { label: '按教练', value: 'coach' }]}
                />
                {/* 人次按签到次数计：一人一次消 2 节只算 1 人次，课时数单列 */}
                <Table rowKey="dimension" size="small" loading={loading} columns={consumeColumns} dataSource={consumeRows} pagination={false} />
              </Space>
            ),
          },
          {
            key: 'renew',
            label: '续费汇总',
            children: <Table rowKey="month" size="small" loading={loading} columns={renewColumns} dataSource={renewRows} pagination={false} />,
          },
          {
            key: 'active',
            label: '学员活跃度',
            children: (
              <>
                <Text type="secondary" style={{ marginBottom: 8, display: 'block' }}>
                  可识别流失学员：区间内没有上课记录的排在最前，其次按最近一次上课时间从早到晚（PRD 4.9）
                </Text>
                <Table rowKey="studentId" size="small" loading={loading} columns={activeColumns} dataSource={activeRows} pagination={{ pageSize: 10 }} />
              </>
            ),
          },
          {
            key: 'alert',
            label: '预警名单',
            children: <Table rowKey="id" size="small" loading={loading} columns={alertColumns} dataSource={alertStudents} pagination={false} />,
          },
        ]}
      />
      <Button type="primary" style={{ marginTop: 12 }} loading={loading} onClick={load}>
        查询当前区间
      </Button>
    </PageCard>
  )
}
