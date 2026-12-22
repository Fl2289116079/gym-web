/** 教练详情抽屉（v1.4.0）：在教练管理点教练姓名打开。
 *  今日课程 / 当月消课记录 / 续费记录 / 所属学员，各给一份摘要，「查看全部」直接跳到对应页面，这里不重复做完整列表。
 *  消课、续费都按「当前归属该教练的学员」统计（续费由分馆长经办，没有「教练」这一栏，只能按学员归属算） */
import { useEffect, useMemo, useState } from 'react'
import { Button, Drawer, Input, Space, Table, Tabs, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { useNavigate } from 'react-router-dom'
import dayjs from 'dayjs'
import { coachApi, consumptionApi } from '@/api/students'
import { dashboardApi, scheduleApi } from '@/api/system'
import { lessonTimeText } from '@/components/Timetable'
import { getAlerts, alertRowStyle, useThreshold } from '@/utils/alert'
import { useIsTouchDevice } from '@/utils/device'
import { fmtDate, fmtDateTime, fmtMoney } from '@/utils/format'
import type { Consumption, MonthRenewalRecord, Student, TimetableCell } from '@/types'

const { Text } = Typography
/** 各摘要最多显示的条数，超出给「查看全部」 */
const BRIEF = 5

/** 这位教练今天要上的课：取自每周课表里「今天周几」的那一列（v1.5.0 排课改为每周循环的班级） */
function todayClasses(data: { cells: TimetableCell[] } | null, today: string): TimetableCell[] {
  const weekday = dayjs(today).day() || 7
  return (data?.cells ?? []).filter((c) => c.weekday === weekday).sort((a, b) => a.startTime.localeCompare(b.startTime))
}

export default function CoachDetailDrawer(props: { coach: { id: number; name: string; phone: string; status: number }; onClose: () => void }) {
  const { coach } = props
  const navigate = useNavigate()
  // 触屏设备抽屉全屏展示（PRD V2.9 附录 C）
  const isTouch = useIsTouchDevice()
  const threshold = useThreshold()
  const today = dayjs().format('YYYY-MM-DD')
  const monthStart = dayjs().format('YYYY-MM-01')
  const monthEnd = dayjs().format('YYYY-MM-DD')

  const [schedule, setSchedule] = useState<TimetableCell[] | null>(null)
  const [consumptions, setConsumptions] = useState<{ list: Consumption[]; total: number } | null>(null)
  const [renewals, setRenewals] = useState<MonthRenewalRecord[] | null>(null)
  const [students, setStudents] = useState<Student[] | null>(null)
  const [keyword, setKeyword] = useState('')

  useEffect(() => {
    let alive = true
    scheduleApi.timetable({ coachId: coach.id, date: today }).then((d) => alive && setSchedule(todayClasses(d, today))).catch(() => undefined)
    consumptionApi.list({ ownerCoachId: coach.id, start: monthStart, end: monthEnd, pageNum: 1, pageSize: BRIEF })
      .then((d) => alive && setConsumptions({ list: d.list, total: d.total }))
      .catch(() => undefined)
    dashboardApi.monthRenewals({ coachId: coach.id }).then((d) => alive && setRenewals(d.records)).catch(() => undefined)
    coachApi.students(coach.id).then((d) => alive && setStudents(d)).catch(() => undefined)
    return () => { alive = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [coach.id])

  const scheduleColumns: ColumnsType<TimetableCell> = [
    { title: '时间', key: 'time', width: 150, render: (_, c) => <Text strong>{lessonTimeText(c)}</Text> },
    { title: '课程类型', dataIndex: 'project', width: 100, render: (v: string) => <Tag color="blue">{v}</Tag> },
    { title: '学员数', dataIndex: 'studentCount', width: 70, render: (v: number) => `${v} 人` },
  ]

  const consumeColumns: ColumnsType<Consumption> = [
    { title: '消课时间', dataIndex: 'consumeTime', width: 145, render: fmtDateTime },
    {
      title: '学员', dataIndex: 'studentName', width: 110,
      render: (v: string, r) => (r.unlimited ? `${v}（不限次）` : v),
    },
    { title: '项目', dataIndex: 'project', width: 80 },
    { title: '消课数', dataIndex: 'lessonCount', width: 70, render: (v: number | undefined, r) => (r.unlimited ? '签到' : v ?? 1) },
    { title: '任课教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '-' },
  ]

  const renewalColumns: ColumnsType<MonthRenewalRecord> = [
    { title: '续费时间', dataIndex: 'renewTime', width: 145, render: fmtDateTime },
    { title: '学员', dataIndex: 'studentName', width: 100, render: (v: string) => <Text strong>{v}</Text> },
    { title: '续费金额', dataIndex: 'price', width: 100, render: (v: number) => fmtMoney(Number(v)) },
    {
      title: '续费课时', dataIndex: 'lessonCount', width: 110,
      render: (v: number, r) => (r.unlimited ? <Tag color="purple">不限次续期</Tag> : `+${v} 课时`),
    },
    { title: '新到期时间', dataIndex: 'expireDate', width: 105, render: (v: string | null) => (v ? fmtDate(v) : '-') },
  ]

  const studentColumns: ColumnsType<Student> = [
    { title: '姓名', dataIndex: 'name', width: 90, render: (v: string) => <Text strong>{v}</Text> },
    { title: '项目', dataIndex: 'project', width: 90 },
    {
      title: '剩余课时', dataIndex: 'lessonCount', width: 85,
      render: (_: number, r) => (r.unlimited ? <Tag color="purple">不限次</Tag> : r.lessonCount),
    },
    { title: '到期时间', dataIndex: 'expireDate', width: 105, render: (v: string) => fmtDate(v) },
    { title: '积分', dataIndex: 'pointCount', width: 70, render: (v: number) => v ?? 0 },
    { title: '所属教练', dataIndex: 'coachName', width: 120, ellipsis: true, render: (v: string | null) => v ?? '-' },
  ]

  const studentRows = useMemo(() => {
    const all = students ?? []
    const kw = keyword.trim()
    return kw ? all.filter((s) => s.name.includes(kw) || s.parentPhone.includes(kw)) : all
  }, [students, keyword])

  const jump = (to: string, label: string) => (
    <div style={{ marginTop: 8 }}>
      <Button type="link" size="small" style={{ paddingLeft: 0 }} onClick={() => navigate(to)}>查看全部：{label}</Button>
    </div>
  )

  const loading = (v: unknown) => v === null

  const items = [
    {
      key: 'today',
      label: `今日课程（${schedule?.length ?? 0}）`,
      children: (
        <>
          <Table
            rowKey="classId" size="small" loading={loading(schedule)} pagination={false}
            columns={scheduleColumns} dataSource={schedule ?? []}
            locale={{ emptyText: '今天没有排课' }}
            // 点一行进入这一节课的课程详情（学员姓名、签到情况）
            onRow={(c) => ({
              style: { cursor: 'pointer' },
              onClick: () => navigate(`/schedule/class/${c.classId}?date=${today}`),
            })}
          />
          {jump(`/schedule?coachId=${coach.id}`, '排课')}
        </>
      ),
    },
    {
      key: 'consume',
      label: `当月消课记录（${consumptions?.total ?? 0}）`,
      children: (
        <>
          <Table
            rowKey="id" size="small" loading={loading(consumptions)} pagination={false}
            columns={consumeColumns} dataSource={consumptions?.list ?? []} scroll={{ x: 500 }}
            locale={{ emptyText: '本月暂无消课记录' }}
          />
          {jump(`/records?ownerCoachId=${coach.id}&start=${monthStart}&end=${monthEnd}`, '消课记录')}
        </>
      ),
    },
    {
      key: 'renewal',
      label: `本月续费记录（${renewals?.length ?? 0}）`,
      children: (
        <>
          <Table
            rowKey="id" size="small" loading={loading(renewals)} pagination={false}
            columns={renewalColumns} dataSource={(renewals ?? []).slice(0, BRIEF)} scroll={{ x: 560 }}
            locale={{ emptyText: '本月暂无续费记录' }}
          />
          {jump(`/dashboard/renewals?coachId=${coach.id}`, '续费详情')}
        </>
      ),
    },
    {
      key: 'students',
      label: `所属学员（${students?.length ?? 0}）`,
      children: (
        <>
          <Input.Search
            size="small" style={{ width: 220, marginBottom: 8 }} placeholder="姓名 / 电话" allowClear
            onSearch={setKeyword}
          />
          <Table
            rowKey="id" size="small" loading={loading(students)}
            columns={studentColumns} dataSource={studentRows} scroll={{ x: 600 }}
            pagination={studentRows.length > 8 ? { pageSize: 8, size: 'small', showTotal: (t) => `共 ${t} 名学员` } : false}
            locale={{ emptyText: keyword ? '没有匹配的学员' : '名下暂无学员，可在「学员指派」里指派' }}
            onRow={(r) => ({
              style: {
                ...alertRowStyle(getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited), r.lessonCount, r.unlimited),
              },
            })}
          />
          {studentRows.length > 8 && <Text type="secondary" style={{ fontSize: 12 }}>预警着色规则与学员管理一致</Text>}
        </>
      ),
    },
  ]

  return (
    <Drawer
      open
      width={isTouch ? '100%' : 720}
      title={`教练详情 - ${coach.name}`}
      onClose={props.onClose}
      destroyOnClose
    >
      <Space size={16} style={{ marginBottom: 8 }} wrap>
        <Text type="secondary">登录手机号：{coach.phone}</Text>
        {coach.status === 1 ? <Tag color="green">在职</Tag> : <Tag color="red">已停用</Tag>}
      </Space>
      <Tabs defaultActiveKey="today" items={items} />
    </Drawer>
  )
}
