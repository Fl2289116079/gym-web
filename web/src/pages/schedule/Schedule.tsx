/** 排课（PRD 4.14 FR-16）：按日期查看课表、新增排课（可每周重复）、取消课程。
 *  教练只看/只排自己的课，学员也只能选自己所带的；分馆长/超管可给任意在职教练排课。
 *  教练工作台的「今日/明日上课提醒」读自这里的数据。
 *  v1.4.0：选人范围按学员的全部归属教练匹配（一名学员可多名教练）；支持带 date / coachId 进来（教练详情「今日课程」） */
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Button, DatePicker, Form, Modal, Popconfirm, Select, Space, Table, Tag, TimePicker,
  Typography, message,
} from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { useSearchParams } from 'react-router-dom'
import { scheduleApi } from '@/api/system'
import { coachApi, studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import { useDictStore } from '@/stores/dict'
import { coachIdsOf } from '@/utils/constants'
import { idParam } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import type { Coach, ScheduleClass, Student } from '@/types'

const { Text } = Typography

interface ScheduleForm {
  date: Dayjs
  startTime: Dayjs
  endTime?: Dayjs
  project: string
  coachId?: number
  studentIds: number[]
  repeatUntil?: Dayjs
}

const timeText = (c: ScheduleClass) => (c.endTime ? `${c.startTime}–${c.endTime}` : c.startTime)

/** 地址栏里的日期（yyyy-MM-dd 严格校验），没有或格式不对返回 null */
function dateParam(v: string | null): Dayjs | null {
  if (!v) return null
  const d = dayjs(v, 'YYYY-MM-DD', true)
  return d.isValid() ? d : null
}

export default function Schedule() {
  const role = useAuthStore((s) => s.user?.role)
  // 教练的课表固定是本人的：不显示教练筛选，也不请求 /coaches（该接口对教练是 403）
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  const dict = useDictStore()
  const isMobile = useIsMobile()
  const [searchParams, setSearchParams] = useSearchParams()
  // 教练详情「今日课程」跳转过来时带 date / coachId
  const [date, setDate] = useState<Dayjs>(() => dateParam(searchParams.get('date')) ?? dayjs())
  const [coachId, setCoachId] = useState<number | undefined>(() => idParam(searchParams.get('coachId')))
  const [rows, setRows] = useState<ScheduleClass[]>([])
  const [loading, setLoading] = useState(false)
  const [coaches, setCoaches] = useState<Coach[]>([])
  const [students, setStudents] = useState<Student[]>([])
  const [formOpen, setFormOpen] = useState(false)
  const [saving, setSaving] = useState(false)
  const [form] = Form.useForm<ScheduleForm>()
  const formCoachId = Form.useWatch('coachId', form)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      setRows(await scheduleApi.list(date.format('YYYY-MM-DD'), manager ? coachId : undefined))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [date, coachId, manager])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
  }, [dict])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    if (manager) coachApi.list().then(setCoaches).catch(() => undefined)
    // 跳转参数只在进入时读一次，随后清掉，免得刷新时又跳回旧条件
    if (searchParams.size > 0) setSearchParams({}, { replace: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [manager])

  const openForm = async () => {
    form.resetFields()
    form.setFieldsValue({
      date,
      coachId: manager ? coachId : undefined,
      project: dict.projects[0]?.label,
      studentIds: [],
    })
    setFormOpen(true)
    // 打开表单时再取学员名单（按数据范围返回：教练拿到的是本人在带的学员）
    try {
      setStudents(await studentApi.listAll())
    } catch {
      /* 拦截器已提示 */
    }
  }

  /** 选人范围：管理侧选定教练后只列归属该教练的学员，免得在全馆名单里翻找（学员可归属多名教练，任一匹配即可） */
  const studentOptions = useMemo(() => {
    const pool = manager && formCoachId ? students.filter((s) => coachIdsOf(s).includes(formCoachId)) : students
    return pool.map((s) => ({ label: `${s.name}（${s.project}）`, value: s.id }))
  }, [students, formCoachId, manager])

  const onCreate = async (values: ScheduleForm) => {
    if (values.endTime && !values.endTime.isAfter(values.startTime)) {
      message.error('结束时间须晚于开始时间')
      return
    }
    setSaving(true)
    try {
      const count = await scheduleApi.create({
        date: values.date.format('YYYY-MM-DD'),
        startTime: values.startTime.format('HH:mm'),
        endTime: values.endTime?.format('HH:mm'),
        project: values.project,
        coachId: values.coachId,
        studentIds: values.studentIds,
        repeatUntil: values.repeatUntil?.format('YYYY-MM-DD'),
      })
      message.success(count > 1 ? `已排课，每周重复共 ${count} 节` : '已排课')
      setFormOpen(false)
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  const cancel = async (c: ScheduleClass) => {
    try {
      await scheduleApi.remove(c.scheduleId)
      message.success('已取消该节课')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<ScheduleClass> = [
    { title: '时间', key: 'time', width: 120, render: (_, c) => <Text strong>{timeText(c)}</Text> },
    {
      title: '课程类型', dataIndex: 'project', width: 110,
      render: (v: string) => <Tag color="blue">{v}</Tag>,
    },
    ...(manager ? [{ title: '教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '-' } as ColumnsType<ScheduleClass>[number]] : []),
    {
      title: '学员数', dataIndex: 'studentCount', width: 80,
      render: (v: number) => `${v} 人`,
    },
    {
      title: '上课学员', key: 'students', ellipsis: true,
      render: (_, c) => c.students.map((s) => s.name).join('、') || '-',
    },
    {
      title: '操作', key: 'op', width: isMobile ? 80 : 100,
      render: (_, c) => (
        <Popconfirm
          title="取消这节课？"
          description={`${c.project} ${c.lessonDate} ${timeText(c)}`}
          okText="确认取消"
          okButtonProps={{ danger: true }}
          onConfirm={() => cancel(c)}
        >
          <Button type="link" size="small" danger>取消课程</Button>
        </Popconfirm>
      ),
    },
  ]

  const isToday = date.isSame(dayjs(), 'day')

  return (
    <PageCard
      title="排课"
      tools={
        <>
          <Button size="small" onClick={() => setDate(dayjs(date).subtract(1, 'day'))}>前一天</Button>
          <DatePicker
            size="small"
            value={date}
            allowClear={false}
            onChange={(v) => v && setDate(v)}
            format="YYYY-MM-DD"
          />
          <Button size="small" onClick={() => setDate(dayjs(date).add(1, 'day'))}>后一天</Button>
          {!isToday && <Button size="small" type="link" onClick={() => setDate(dayjs())}>回到今天</Button>}
          {manager && (
            <Select
              size="small"
              style={{ width: 110 }}
              placeholder="全部教练"
              allowClear
              value={coachId}
              onChange={setCoachId}
              options={coaches.filter((c) => c.status === 1).map((c) => ({ label: c.name, value: c.id }))}
            />
          )}
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          <Button size="small" type="primary" icon={<PlusOutlined />} onClick={openForm}>新增排课</Button>
        </>
      }
    >
      <Table
        rowKey="scheduleId"
        size="small"
        loading={loading}
        columns={isMobile ? mobile(columns) : columns}
        dataSource={rows}
        pagination={false}
        scroll={isMobile ? { x: 520 } : undefined}
        locale={{ emptyText: `${date.format('M月D日')} 没有排课` }}
      />
      <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
        教练工作台会按这里的课表提醒「今日课程 / 明日课程」（课程类型、时间、学员数）；排课支持每周重复。
      </Text>

      <Modal
        open={formOpen}
        title="新增排课"
        onCancel={() => setFormOpen(false)}
        onOk={() => form.submit()}
        confirmLoading={saving}
        okText="确认排课"
        width={520}
        destroyOnClose
      >
        <Form form={form} layout="vertical" onFinish={onCreate}>
          <Space size={12} align="start" style={{ display: 'flex' }}>
            <Form.Item name="date" label="上课日期 *" rules={[{ required: true, message: '请选择上课日期' }]} style={{ flex: 1 }}>
              <DatePicker style={{ width: '100%' }} format="YYYY-MM-DD" />
            </Form.Item>
            <Form.Item
              name="startTime" label="开始时间 *"
              rules={[{ required: true, message: '请选择开始时间' }]}
            >
              <TimePicker format="HH:mm" minuteStep={5} style={{ width: 110 }} />
            </Form.Item>
            <Form.Item name="endTime" label="结束时间" extra="选填">
              <TimePicker format="HH:mm" minuteStep={5} style={{ width: 110 }} />
            </Form.Item>
          </Space>
          <Form.Item name="project" label="课程类型 *" rules={[{ required: true, message: '请选择课程类型' }]}>
            <Select options={dict.projects.map((p) => ({ label: p.label, value: p.label }))} />
          </Form.Item>
          {manager && (
            <Form.Item name="coachId" label="上课教练 *" rules={[{ required: true, message: '请选择上课教练' }]}>
              <Select
                placeholder="请选择教练"
                onChange={() => form.setFieldValue('studentIds', [])}
                options={coaches.filter((c) => c.status === 1).map((c) => ({ label: c.name, value: c.id }))}
              />
            </Form.Item>
          )}
          <Form.Item
            name="studentIds" label="上课学员 *"
            extra={manager && formCoachId ? '只列出归属该教练的学员' : undefined}
            rules={[{ required: true, message: '请选择上课学员', type: 'array' }]}
          >
            <Select
              mode="multiple"
              placeholder="请选择学员"
              showSearch
              optionFilterProp="label"
              maxTagCount="responsive"
              options={studentOptions}
            />
          </Form.Item>
          <Form.Item
            name="repeatUntil" label="每周重复至"
            extra="选填：从上课日期起，每周同一时间重复排课，直到该日期"
          >
            <DatePicker style={{ width: '100%' }} format="YYYY-MM-DD" />
          </Form.Item>
        </Form>
      </Modal>
    </PageCard>
  )
}

/** 手机窄屏：把「操作」列挪到首列之后，取消按钮不用横滑就能点到 */
function mobile(columns: ColumnsType<ScheduleClass>): ColumnsType<ScheduleClass> {
  const op = columns.find((c) => c.key === 'op')
  if (!op) return columns
  return [columns[0], op, ...columns.slice(1).filter((c) => c !== op)]
}
