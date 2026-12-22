/** 课程详情（v1.5.0）：某个班某一天的一节课。
 *  教练工作台「今日课程」整行可点进来，排课页点课表格子也进这里。
 *  显示上课时间（周几 + 起止）、课程类型、教练和每名学员这一节的签到情况，可按课次前后翻看。
 *  教练能改自己的班、分馆长及以上能改本馆的班：周几、时间、课程类型、教练、最高人数、启停，增减固定学员，删除班级。
 *  v1.7.0：名单里能给学员补记请假（时间不限，忘点的第二天也能补；已自动签到的那节退回课时与当日积分） */
import { modalWidth } from '@/utils/responsive'
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Button, DatePicker, Descriptions, Form, Input, InputNumber, Modal, Popconfirm, Result, Select, Space, Switch, Table, Tag,
  Typography, message,
} from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { LeftOutlined, PlusOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { scheduleApi } from '@/api/system'
import { coachApi, studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import { useDictStore } from '@/stores/dict'
import { idParam, parseHM } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import { lessonTimeText } from '@/components/Timetable'
import { WEEKDAY_NAMES, type ClassRoster, type ClassRosterStudent, type Coach, type ScheduleClass, type ScheduleSave, type Student } from '@/types'

const { Text } = Typography

const WEEKDAY_OPTIONS = WEEKDAY_NAMES.slice(1).map((label, i) => ({ label, value: i + 1 }))

const SOURCE_LABEL: Record<ClassRosterStudent['source'], string> = {
  FIXED: '固定班级',
  BOOKING: '约课',
  WAITLIST: '候补补进',
}

/** 这一节的签到状态标签 */
function StatusTag({ s }: { s: ClassRosterStudent }) {
  if (s.status === 'SIGNED') return <Tag color="green">已签到</Tag>
  if (s.status === 'LEAVE') return <Tag color="orange">已请假，不扣课时</Tag>
  if (s.status === 'SKIPPED') return <Tag color="red">未签到{s.message ? `：${s.message}` : ''}</Tag>
  return <Tag>待上课</Tag>
}

interface EditForm {
  weekday: number
  /** 手输「时:分」（v1.6.0：TimePicker 的滚动面板手机上滑不动） */
  startTime: string
  endTime: string
  project: string
  coachId?: number
  capacity?: number | null
  enabled: boolean
}

export default function ClassDetail() {
  // 教练的课表固定是本人的：不显示教练筛选，也不请求 /coaches（该接口对教练是 403）
  const manager = useAuthStore((s) => s.user?.role === 'SUPER_ADMIN' || s.user?.role === 'BRANCH_ADMIN')
  const dict = useDictStore()
  const isMobile = useIsMobile()
  const navigate = useNavigate()
  const classId = idParam(useParams().classId ?? null)
  const [searchParams] = useSearchParams()
  // 要看的课次日期（必须是这个班上课的那一天）；从地址栏进来时带 date
  const [date, setDate] = useState<string>(() => searchParams.get('date') ?? dayjs().format('YYYY-MM-DD'))
  const [cls, setCls] = useState<ScheduleClass | null>(null)
  const [roster, setRoster] = useState<ClassRoster | null>(null)
  const [loading, setLoading] = useState(true)
  const [missing, setMissing] = useState(false)
  const [coaches, setCoaches] = useState<Coach[]>([])
  const [students, setStudents] = useState<Student[]>([])
  const [adding, setAdding] = useState<number[]>([])
  const [editOpen, setEditOpen] = useState(false)
  const [saving, setSaving] = useState(false)
  const [form] = Form.useForm<EditForm>()

  const weekday = cls?.weekday ?? (dayjs(date).day() || 7)
  /** 任意一天换算成它那一周（周一为第一天，与服务端一致）里周几为 wd 的日期。
   *  不用 startOf('week')：zh-cn 区域 weekStart=1，它返回的已是周一，再 +1 天会把周一的课定位到周二（v7.0 修复） */
  const lessonDateOf = (d: Dayjs, wd: number): string =>
    d.add(wd - (d.day() || 7), 'day').format('YYYY-MM-DD')

  const load = useCallback(async () => {
    if (!classId) {
      setMissing(true)
      setLoading(false)
      return
    }
    setLoading(true)
    try {
      const [c, r] = await Promise.all([scheduleApi.get(classId), scheduleApi.roster(classId, date)])
      setCls(c)
      setRoster(r)
      setMissing(false)
    } catch {
      // 班级不存在或无权查看（接口已提示）；不一定是被删了，所以已有内容时保留
      setMissing(true)
    } finally {
      setLoading(false)
    }
  }, [classId, date])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
  }, [dict])

  useEffect(() => {
    if (manager) coachApi.list().then(setCoaches).catch(() => undefined)
  }, [manager])

  // 加固定学员的候选名单（按数据范围返回：教练拿到的是本人在带的学员）
  useEffect(() => {
    studentApi.listAll().then(setStudents).catch(() => undefined)
  }, [])

  const shiftLesson = (days: number) => setDate(dayjs(date).add(days, 'day').format('YYYY-MM-DD'))

  const openEdit = () => {
    if (!cls) return
    form.resetFields()
    form.setFieldsValue({
      weekday: cls.weekday,
      startTime: cls.startTime,
      endTime: cls.endTime,
      project: cls.project,
      coachId: cls.coachId,
      capacity: cls.capacity,
      enabled: cls.status === 1,
    })
    setEditOpen(true)
  }

  const onSave = async (v: EditForm) => {
    const start = parseHM(v.startTime)
    const end = parseHM(v.endTime)
    if (!start || !end) {
      message.error('上课时间须为「时:分」（如 16:25）')
      return
    }
    if (!end.isAfter(start)) {
      message.error('下课时间须晚于上课时间')
      return
    }
    setSaving(true)
    try {
      const payload: ScheduleSave = {
        weekday: v.weekday,
        startTime: start.format('HH:mm'),
        endTime: end.format('HH:mm'),
        project: v.project,
        coachId: manager ? v.coachId : undefined,
        capacity: v.capacity || 0,
        status: v.enabled ? 1 : 0,
      }
      const saved = await scheduleApi.update(classId!, payload)
      setCls(saved)
      setEditOpen(false)
      message.success('已保存')
      // 周几改了的话，正在看的日期不再是上课日：换到那一周新的上课日
      setDate(lessonDateOf(dayjs(date), v.weekday))
      // 生效日期等由服务端调整，重新读一遍
      scheduleApi.get(classId!).then(setCls).catch(() => undefined)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  const confirmAdd = async () => {
    if (adding.length === 0) return
    try {
      setCls(await scheduleApi.addStudents(classId!, adding))
      message.success(`已加入 ${adding.length} 名学员`)
      setAdding([])
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const removeStudent = async (studentId: number) => {
    try {
      await scheduleApi.removeStudent(classId!, studentId)
      message.success('已移出班级')
      setCls(await scheduleApi.get(classId!))
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const removeClass = async () => {
    try {
      await scheduleApi.remove(classId!)
      message.success('已删除该班级')
      navigate('/schedule')
    } catch {
      /* 拦截器已提示 */
    }
  }

  /** 给学员补记请假（v1.7.0）：时间不限，忘点的课后第二天也能补；已签到的那节由服务端退回课时与积分 */
  const markLeave = async (r: ClassRosterStudent) => {
    try {
      await scheduleApi.leaveStudent(classId!, r.studentId, { date })
      message.success(`已给 ${r.name} 记请假`)
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const inClass = useMemo(() => new Set((cls?.students ?? []).map((s) => String(s.studentId))), [cls])
  const addOptions = students
    .filter((s) => !inClass.has(String(s.id)))
    .map((s) => ({ label: `${s.name}（${s.project}）`, value: s.id }))

  const rosterColumns: ColumnsType<ClassRosterStudent> = [
    { title: '学员姓名', dataIndex: 'name', width: 100, render: (v: string) => <Text strong>{v}</Text> },
    {
      title: '课时', key: 'lessons', width: 90,
      render: (_, r) => (r.unlimited ? <Tag color="purple">不限次</Tag> : r.lessonCount ?? 0),
    },
    {
      title: '来源', dataIndex: 'source', width: 100,
      render: (v: ClassRosterStudent['source']) => (v === 'FIXED' ? SOURCE_LABEL.FIXED : <Tag color={v === 'BOOKING' ? 'blue' : 'cyan'}>{SOURCE_LABEL[v]}</Tag>),
    },
    { title: '签到情况', key: 'status', render: (_, r) => <StatusTag s={r} /> },
    {
      title: '操作', key: 'op', width: isMobile ? 76 : 90,
      render: (_, r) =>
        r.status === 'LEAVE' ? (
          <Text type="secondary" style={{ fontSize: 12 }}>—</Text>
        ) : (
          <Popconfirm
            title={`给 ${r.name} 记请假？`}
            description="这节课不扣课时；已自动签到的会退回课时和当日上课积分"
            okText="确认请假"
            onConfirm={() => markLeave(r)}
          >
            <Button size="small" type="link">请假</Button>
          </Popconfirm>
        ),
    },
  ]

  const memberColumns: ColumnsType<ScheduleClass['students'][number]> = [
    { title: '学员姓名', dataIndex: 'name', width: 100, render: (v: string) => <Text strong>{v}</Text> },
    { title: '项目', dataIndex: 'project', width: 100 },
    {
      title: '课时', key: 'lessons', width: 90,
      render: (_, r) => (r.unlimited ? <Tag color="purple">不限次</Tag> : r.lessonCount ?? 0),
    },
    {
      title: '操作', key: 'op', width: isMobile ? 80 : 100,
      render: (_, r) => (
        <Popconfirm
          title="移出这个班级？"
          description="之后不再自动签到；之前的签到记录保留"
          okText="确认移出"
          okButtonProps={{ danger: true }}
          onConfirm={() => removeStudent(r.studentId)}
        >
          <Button type="link" size="small" danger>移出班级</Button>
        </Popconfirm>
      ),
    },
  ]

  if (!classId) {
    return <Result status="404" title="班级不存在" extra={<Button type="primary" onClick={() => navigate('/schedule')}>返回排课</Button>} />
  }

  const items = roster?.students ?? []
  const counts = {
    signed: items.filter((s) => s.status === 'SIGNED').length,
    leave: items.filter((s) => s.status === 'LEAVE').length,
    skipped: items.filter((s) => s.status === 'SKIPPED').length,
  }
  const isToday = date === dayjs().format('YYYY-MM-DD')

  return (
    <PageCard
      title={cls ? `${cls.project} · ${lessonTimeText(cls)}` : '课程详情'}
      tools={
        <>
          <Button size="small" onClick={() => navigate('/schedule')}>返回排课</Button>
          <Button size="small" type="primary" disabled={!cls} onClick={openEdit}>编辑</Button>
          <Popconfirm
            title="删除这个班级？"
            description="班里的学员和之后的约课一并清除，已上的课次与消课记录保留"
            okText="确认删除"
            okButtonProps={{ danger: true }}
            onConfirm={removeClass}
            disabled={!cls}
          >
            <Button size="small" danger disabled={!cls}>删除班级</Button>
          </Popconfirm>
        </>
      }
    >
      {missing && !cls ? (
        <Result
          status="warning"
          title="班级不存在或无权查看"
          extra={<Button type="primary" onClick={() => navigate('/schedule')}>返回排课</Button>}
        />
      ) : (
        <>
          <Descriptions
            size="small"
            column={{ xs: 2, sm: 3 }}
            items={[
              { key: 'time', label: '上课时间', children: cls ? `${lessonTimeText(cls)} 每周` : '-' },
              { key: 'project', label: '课程类型', children: cls?.project },
              { key: 'coach', label: '上课教练', children: cls?.coachName ?? '-' },
              {
                key: 'capacity', label: '最高人数',
                children: cls?.capacity ? `${cls.capacity} 人` : '不限人数',
              },
              { key: 'count', label: '固定学员', children: cls ? `${cls.studentCount} 人` : '-' },
              {
                key: 'status', label: '状态',
                children: !cls ? '-' : cls.status === 1 ? <Tag color="green">启用中</Tag> : <Tag color="red">已停用</Tag>,
              },
            ]}
          />

          <div style={{ marginTop: 16, display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
            <Text strong>这一节课的学员</Text>
            <Button size="small" icon={<LeftOutlined />} onClick={() => shiftLesson(-7)}>上一课</Button>
            <DatePicker
              size="small"
              value={dayjs(date)}
              allowClear={false}
              onChange={(v) => v && setDate(lessonDateOf(v, weekday))}
              // 只有这个班上课的那一天可选
              disabledDate={(d) => d.day() !== (weekday % 7)}
              format="YYYY-MM-DD"
            />
            <Button size="small" onClick={() => shiftLesson(7)}>下一课</Button>
            {!isToday && <Button size="small" type="link" onClick={() => setDate(dayjs().format('YYYY-MM-DD'))}>回到今天</Button>}
            <Text type="secondary" style={{ fontSize: 12 }}>
              {WEEKDAY_NAMES[weekday]}（{date}）
            </Text>
          </div>
          <Table
            rowKey="studentId"
            size="small"
            loading={loading}
            columns={rosterColumns}
            dataSource={items}
            pagination={false}
            scroll={isMobile ? { x: 420 } : undefined}
            locale={{ emptyText: '这一节课没有学员' }}
          />
          <Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
            {roster?.processed
              ? `已下课并自动签到：签到 ${counts.signed} 人，请假 ${counts.leave} 人，未签到 ${counts.skipped} 人`
              : `共 ${items.length} 人，下课后系统自动签到并扣课时（约课的学员只来这一节）`}
          </Text>

          <div style={{ marginTop: 24, display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
            <Text strong>固定学员（{cls?.studentCount ?? 0}）</Text>
            <Text type="secondary" style={{ fontSize: 12 }}>每周都来上的学员；可以之后在新增 / 编辑学员时选班</Text>
          </div>
          <Table
            rowKey="studentId"
            size="small"
            loading={loading && !cls}
            columns={memberColumns}
            dataSource={cls?.students ?? []}
            pagination={false}
            locale={{ emptyText: '还没有固定学员' }}
          />
          <Space style={{ marginTop: 8 }} wrap>
            <Select
              mode="multiple"
              style={{ minWidth: 240 }}
              placeholder="选择要加入的学员"
              showSearch
              optionFilterProp="label"
              maxTagCount="responsive"
              // 手机上选项列表向下弹会落到屏幕外，往下滑动看列表容易误触返回：固定向上弹（v6.0 需求文档）
              placement="topLeft"
              value={adding}
              onChange={setAdding}
              options={addOptions}
            />
            <Button icon={<PlusOutlined />} disabled={adding.length === 0} onClick={confirmAdd}>加入班级</Button>
          </Space>
        </>
      )}

      <Modal
        open={editOpen}
        title="编辑班级"
        onCancel={() => setEditOpen(false)}
        onOk={() => form.submit()}
        confirmLoading={saving}
        okText="保存"
        width={modalWidth(520)}
        destroyOnClose
      >
        <Form form={form} layout="vertical" onFinish={onSave}>
          {manager && (
            <Form.Item name="coachId" label="上课教练 *" rules={[{ required: true, message: '请选择教练' }]}>
              <Select options={coaches.filter((c) => c.status === 1).map((c) => ({ label: c.name, value: c.id }))} />
            </Form.Item>
          )}
          <Space size={12} align="start" style={{ display: 'flex' }} wrap>
            <Form.Item name="weekday" label="周几 *" rules={[{ required: true, message: '请选择周几' }]} style={{ flex: 1, minWidth: 120 }}>
              <Select options={WEEKDAY_OPTIONS} />
            </Form.Item>
            <Form.Item name="startTime" label="上课时间 *" rules={[{ required: true, message: '请输入上课时间' }]}>
              {/* 不用数字键盘：手机数字键盘没有冒号（v7.0 需求文档） */}
              <Input maxLength={5} placeholder="时:分，如 16:25" style={{ width: 130 }} />
            </Form.Item>
            <Form.Item name="endTime" label="下课时间 *" rules={[{ required: true, message: '请输入下课时间' }]}>
              <Input maxLength={5} placeholder="时:分，如 17:50" style={{ width: 130 }} />
            </Form.Item>
          </Space>
          <Form.Item name="project" label="课程类型 *" rules={[{ required: true, message: '请选择课程类型' }]}>
            <Select options={dict.projects.map((p) => ({ label: p.label, value: p.label }))} />
          </Form.Item>
          <Form.Item
            name="capacity" label="最高人数"
            extra={cls ? (cls.capacity ? `不能小于当前固定学员数（${cls.studentCount} 人）` : '不填表示不限人数') : undefined}
          >
            <InputNumber min={1} precision={0} style={{ width: 160 }} placeholder="不限人数" />
          </Form.Item>
          <Form.Item name="enabled" label="启用" valuePropName="checked" extra="停用后不再上课、不自动签到；恢复后从当天起按原时间上课">
            <Switch checkedChildren="启用中" unCheckedChildren="已停用" />
          </Form.Item>
        </Form>
        <Text type="secondary" style={{ fontSize: 12 }}>
          改了周几、时间或教练后，从今天起按新安排上课，之前的课不补；之后的约课作废
        </Text>
      </Modal>
    </PageCard>
  )
}
