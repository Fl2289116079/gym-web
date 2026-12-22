/** 排课（v1.5.0，PRD 4.14 FR-16）：每周固定时间上课的班级 + 周课表。
 *  新增排课只需选教练、周几、课程类型、上课时间（最高人数和学员选填）——不再选上课日期、起止时间和每周重复：
 *  学员报课即为开始时间，课时消耗完即为结束时间。
 *  教练只看 / 只排自己的班；分馆长及以上看本馆全部教练的课程总表（每个班显示上课教练姓名和学员数量），可按教练筛选。
 *  点课表格子进入课程详情；选了班的学员每天下课后由系统自动签到 */
import { modalWidth } from '@/utils/responsive'
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Button, Checkbox, Form, Input, InputNumber, Modal, Popconfirm, Select, Space, Tag, Typography, message,
} from 'antd'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import dayjs, { Dayjs } from 'dayjs'
import { useNavigate } from 'react-router-dom'
import { branchApi, scheduleApi } from '@/api/system'
import { coachApi, studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import { useDictStore } from '@/stores/dict'
import { coachIdsOf } from '@/utils/constants'
import { idParam, parseHM } from '@/utils/format'
import { useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import Timetable, { lessonTimeText } from '@/components/Timetable'
import { WEEKDAY_NAMES, type Branch, type Coach, type ScheduleClass, type ScheduleSave, type Student, type Timetable as TimetableData } from '@/types'

const { Text } = Typography

/** 新增排课表单里「上课时间」选自定义时的取值 */
const CUSTOM_SLOT = 'custom'

interface ClassForm {
  coachId?: number
  weekday: number
  project: string
  /** 已有的时间段「HH:mm–HH:mm」，或 CUSTOM_SLOT 自己填起止时间 */
  slot: string
  /** 自定义时间手动输入「时:分」（v1.6.0：TimePicker 的滚动面板手机上滑不动） */
  startTime?: string
  endTime?: string
  capacity?: number | null
  studentIds: number[]
}

const WEEKDAY_OPTIONS = WEEKDAY_NAMES.slice(1).map((label, i) => ({ label, value: i + 1 }))

/**
 * 上课学员选择（v1.7.0）：内嵌可搜索的勾选名单，代替下拉弹层——
 * 手机上弹层展开会带动页面抖动，最后几名学员落到屏幕外 / 键盘后面选不中（v7.0 需求文档）。
 * 作为受控表单控件使用（Form.Item 传 value / onChange）。
 */
function StudentPicker({ value, onChange, options }: {
  value?: number[]
  onChange?: (v: number[]) => void
  options: { label: string; value: number }[]
}) {
  const [kw, setKw] = useState('')
  const keyword = kw.trim().toLowerCase()
  const picked = value ?? []
  const filtered = keyword ? options.filter((o) => o.label.toLowerCase().includes(keyword)) : options
  const toggle = (id: number, checked: boolean) =>
    onChange?.(checked ? [...picked, id] : picked.filter((v) => v !== id))
  return (
    <div>
      <Input allowClear placeholder="输入姓名搜索学员" value={kw} onChange={(e) => setKw(e.target.value)} style={{ marginBottom: 8 }} />
      <div style={{ maxHeight: 260, overflowY: 'auto', border: '1px solid #f0f0f0', borderRadius: 6, padding: '4px 12px' }}>
        {filtered.length === 0 ? (
          <Text type="secondary" style={{ display: 'block', padding: '8px 0' }}>没有匹配的学员</Text>
        ) : (
          filtered.map((o) => (
            <div key={o.value} style={{ padding: '6px 0', borderBottom: '1px solid #f5f5f5' }}>
              <Checkbox checked={picked.includes(o.value)} onChange={(e) => toggle(o.value, e.target.checked)}>
                {o.label}
              </Checkbox>
            </div>
          ))
        )}
      </div>
      <Text type="secondary" style={{ fontSize: 12 }}>已选 {picked.length} 人{options.length > 0 ? `，共 ${options.length} 人` : ''}</Text>
    </div>
  )
}

/** 课表里出现过的起止时间（「HH:mm–HH:mm」，按开始时间排）：新增排课时直接选，省得每次手填 */
function slotOptions(data: TimetableData | null): { label: string; value: string }[] {
  const set = new Set<string>()
  data?.cells.forEach((c) => set.add(`${c.startTime}–${c.endTime}`))
  return [...set].sort().map((v) => ({ label: v, value: v }))
}

/** 超管按分馆看课表：课表接口对超管返回所有分馆的班，这里按所选分馆的教练过滤 */
function filterByCoaches(data: TimetableData, coachIds: Set<string>): TimetableData {
  const cells = data.cells.filter((c) => coachIds.has(String(c.coachId)))
  const starts = new Set(cells.map((c) => c.startTime))
  return { ...data, cells, slots: data.slots.filter((s) => starts.has(s.startTime)) }
}

export default function Schedule() {
  const role = useAuthStore((s) => s.user?.role)
  const isSuper = role === 'SUPER_ADMIN'
  // 教练的课表固定是本人的：不显示教练筛选，也不请求 /coaches（该接口对教练是 403）
  const manager = isSuper || role === 'BRANCH_ADMIN'
  const navigate = useNavigate()
  const dict = useDictStore()
  const narrow = useIsMobile()
  const [coachId, setCoachId] = useState<number | undefined>(() => idParam(new URLSearchParams(location.search).get('coachId')))
  const [branchId, setBranchId] = useState<number | undefined>()
  const [data, setData] = useState<TimetableData | null>(null)
  const [loading, setLoading] = useState(false)
  const [coaches, setCoaches] = useState<Coach[]>([])
  const [branches, setBranches] = useState<Branch[]>([])
  const [disabled, setDisabled] = useState<ScheduleClass[]>([])
  const [formOpen, setFormOpen] = useState(false)
  const [saving, setSaving] = useState(false)
  const [students, setStudents] = useState<Student[]>([])
  const [form] = Form.useForm<ClassForm>()
  const formCoachId = Form.useWatch('coachId', form)
  const formSlot = Form.useWatch('slot', form)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      let tt = await scheduleApi.timetable(manager ? { coachId } : undefined)
      let cs: Coach[] = []
      if (manager) cs = await coachApi.list(undefined, isSuper ? branchId : undefined)
      // 超管选了分馆：课表按该分馆的教练过滤
      if (isSuper && branchId) tt = filterByCoaches(tt, new Set(cs.map((c) => String(c.id))))
      let all: ScheduleClass[] = []
      try {
        all = await scheduleApi.options(isSuper ? branchId : undefined, true)
      } catch {
        /* 拦截器已提示 */
      }
      setCoaches(cs)
      setData(tt)
      // 已停用的班不在课表里，单独列在下面，好恢复或删除
      setDisabled(all.filter((c) => c.status === 0 && (!coachId || String(c.coachId) === String(coachId))))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [coachId, branchId, manager, isSuper])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
  }, [dict])

  useEffect(() => {
    load()
    // 地址栏参数只在进入时读一次，随后清掉，免得刷新时又跳回旧条件
    if (location.search) navigate(location.pathname, { replace: true })
    if (isSuper) branchApi.list().then(setBranches).catch(() => undefined)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [load])

  const openForm = () => {
    form.resetFields()
    form.setFieldsValue({
      coachId: manager ? coachId : undefined,
      weekday: dayjs().day() === 0 ? 7 : dayjs().day(),
      project: dict.projects[0]?.label,
      slot: undefined,
      capacity: undefined,
      studentIds: [],
    })
    setFormOpen(true)
    // 打开表单时再取学员名单（按数据范围返回：教练拿到的是本人在带的学员）
    studentApi.listAll().then(setStudents).catch(() => undefined)
  }

  /** 选人范围：管理侧选定了教练时只列归属该教练的学员，免得在全馆名单里翻找（学员可归属多名教练，任一匹配即可） */
  const studentOptions = useMemo(() => {
    const pool = manager && formCoachId ? students.filter((s) => coachIdsOf(s).includes(formCoachId)) : students
    return pool.map((s) => ({ label: `${s.name}（${s.project}）`, value: s.id }))
  }, [students, formCoachId, manager])

  const onCreate = async (values: ClassForm) => {
    let start: Dayjs | undefined
    let end: Dayjs | undefined
    if (values.slot === CUSTOM_SLOT) {
      start = parseHM(values.startTime)
      end = parseHM(values.endTime)
    } else {
      const times = values.slot.split('–')
      start = times[0] ? dayjs(times[0], 'HH:mm') : undefined
      end = times[1] ? dayjs(times[1], 'HH:mm') : undefined
    }
    if (!start || !end || !end.isAfter(start)) {
      message.error('上课时间须为「时:分」（如 16:25），且下课时间晚于上课时间')
      return
    }
    setSaving(true)
    try {
      const payload: ScheduleSave = {
        coachId: manager ? values.coachId : undefined,
        weekday: values.weekday,
        project: values.project,
        startTime: start.format('HH:mm'),
        endTime: end.format('HH:mm'),
        // 0 = 不限人数
        capacity: values.capacity || 0,
        studentIds: values.studentIds,
      }
      await scheduleApi.create(payload)
      message.success(`已排课：每周${WEEKDAY_NAMES[values.weekday]} ${start.format('HH:mm')}-${end.format('HH:mm')} ${values.project}`)
      setFormOpen(false)
      // 清掉教练筛选，保证新排的班在课表里看得到
      setCoachId(undefined)
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setSaving(false)
    }
  }

  /** 改启停（已停用的班在这里恢复） */
  const setStatus = async (c: ScheduleClass, status: number) => {
    try {
      await scheduleApi.update(c.classId, { status })
      message.success(status === 1 ? `已恢复：${lessonTimeText(c)} ${c.project}` : '已停用该班级')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const remove = async (c: ScheduleClass) => {
    try {
      await scheduleApi.remove(c.classId)
      message.success('已删除该班级')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const activeCoaches = coaches.filter((c) => c.status === 1)
  const slots = slotOptions(data)
  const isCoach = !manager

  return (
    <PageCard
      title="排课"
      // 手机上收窄卡片内边距，七列课表才放得下、不用横向滑动
      styles={narrow ? { body: { padding: '12px 8px' } } : undefined}
      tools={
        <>
          {manager && (
            <Select
              size="small"
              style={{ width: 120 }}
              placeholder="全部教练"
              allowClear
              value={coachId}
              onChange={setCoachId}
              options={activeCoaches.map((c) => ({ label: c.name, value: c.id }))}
            />
          )}
          {isSuper && branches.length > 1 && (
            <Select
              size="small"
              style={{ width: 120 }}
              placeholder="全部分馆"
              allowClear
              value={branchId}
              onChange={setBranchId}
              options={branches.map((b) => ({ label: b.name, value: b.id }))}
            />
          )}
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          <Button size="small" type="primary" icon={<PlusOutlined />} onClick={openForm}>新增排课</Button>
        </>
      }
    >
      <Typography.Title level={5} style={{ marginTop: 0 }}>
        {isCoach ? '我的课表' : coachId ? `${activeCoaches.find((c) => String(c.id) === String(coachId))?.name ?? ''}的课表` : '课程总表'}
      </Typography.Title>
      <Timetable
        data={data}
        loading={loading}
        showCoach={manager && !coachId}
        emptyText={coachId ? '这位教练还没有排课' : '还没有排课，点右上角「新增排课」'}
        onSelect={(cell, date) => navigate(`/schedule/class/${cell.classId}?date=${date}`)}
      />
      <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
        每个班每周固定时间上课，格子里是课程类型、{manager && !coachId ? '上课教练和' : ''}已报人数
        {manager && !coachId ? '（已报/最高人数）' : ''}。选了班的学员每天下课后系统自动签到并扣课时；点格子查看课程详情、调整学员。
      </Text>

      {disabled.length > 0 && (
        <div style={{ marginTop: 16 }}>
          <Text strong>已停用的班级（{disabled.length}）</Text>
          {disabled.map((c) => (
            <div
              key={String(c.classId)}
              style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap', padding: '6px 0', borderBottom: '1px solid #f0f0f0' }}
            >
              <Text strong>{lessonTimeText(c)}</Text>
              <Tag>{c.project}</Tag>
              {manager && <Text type="secondary">{c.coachName ?? '-'}</Text>}
              <Text type="secondary">已报 {c.studentCount} 人</Text>
              <Space style={{ marginLeft: 'auto' }}>
                <Button type="link" size="small" onClick={() => setStatus(c, 1)}>恢复</Button>
                <Popconfirm
                  title="删除这个班级？"
                  description="班里的学员和之后的约课一并清除，已上的课次与消课记录保留"
                  okText="确认删除"
                  okButtonProps={{ danger: true }}
                  onConfirm={() => remove(c)}
                >
                  <Button type="link" size="small" danger>删除</Button>
                </Popconfirm>
              </Space>
            </div>
          ))}
          <Text type="secondary" style={{ fontSize: 12, display: 'block', marginTop: 4 }}>
            停用的班不再上课、不自动签到，恢复后从当天起按原时间上课
          </Text>
        </div>
      )}

      <Modal
        open={formOpen}
        title="新增排课"
        onCancel={() => setFormOpen(false)}
        onOk={() => form.submit()}
        confirmLoading={saving}
        okText="确认排课"
        width={modalWidth(520)}
        destroyOnClose
      >
        <Form form={form} layout="vertical" onFinish={onCreate}>
          {manager && (
            <Form.Item name="coachId" label="上课教练 *" rules={[{ required: true, message: '请选择教练' }]}>
              <Select
                placeholder="请选择教练"
                onChange={() => form.setFieldValue('studentIds', [])}
                options={activeCoaches.map((c) => ({ label: c.name, value: c.id }))}
              />
            </Form.Item>
          )}
          <Form.Item name="weekday" label="周几 *" rules={[{ required: true, message: '请选择周几' }]}>
            <Select options={WEEKDAY_OPTIONS} />
          </Form.Item>
          <Form.Item name="project" label="课程类型 *" rules={[{ required: true, message: '请选择课程类型' }]}>
            <Select options={dict.projects.map((p) => ({ label: p.label, value: p.label }))} />
          </Form.Item>
          <Space size={12} align="start" style={{ display: 'flex' }} wrap>
            <Form.Item
              name="slot" label="上课时间 *"
              extra={slots.length > 0 ? '可直接选课表里已有的时间段' : undefined}
              rules={[{ required: true, message: '请选择上课时间' }]}
              style={{ flex: 1, minWidth: 160 }}
            >
              <Select
                placeholder="请选择上课时间"
                options={[...slots, { label: '自定义时间…', value: CUSTOM_SLOT }]}
              />
            </Form.Item>
            {formSlot === CUSTOM_SLOT && (
              <>
                <Form.Item name="startTime" label="上课时间 *" rules={[{ required: true, message: '请输入上课时间' }]}>
                  {/* 不用数字键盘：手机数字键盘没有冒号（v7.0 需求文档） */}
                  <Input maxLength={5} placeholder="时:分，如 16:25" style={{ width: 130 }} />
                </Form.Item>
                <Form.Item name="endTime" label="下课时间 *" rules={[{ required: true, message: '请输入下课时间' }]}>
                  <Input maxLength={5} placeholder="时:分，如 17:50" style={{ width: 130 }} />
                </Form.Item>
              </>
            )}
          </Space>
          <Form.Item name="capacity" label="最高人数" extra="选填：不填表示不限人数；满员后学员端约课只能候补">
            <InputNumber min={1} precision={0} style={{ width: 160 }} placeholder="不限人数" />
          </Form.Item>
          <Form.Item
            name="studentIds" label="上课学员"
            extra={manager && formCoachId ? '只列出归属该教练的学员；也可以之后在新增 / 编辑学员时选班' : '选填：也可以之后在新增 / 编辑学员时选班'}
          >
            <StudentPicker options={studentOptions} />
          </Form.Item>
        </Form>
        <Text type="secondary" style={{ fontSize: 12 }}>
          学员报课即为开始时间，课时消耗完即为结束时间；同一教练同一周几同一时间只能有一个班
        </Text>
      </Modal>
    </PageCard>
  )
}
