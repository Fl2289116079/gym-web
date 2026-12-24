/** 学员新增/编辑表单（PRD 4.3 学员档案字段表）。
 *  v1.2.0：所属教练必填；可选「不限次卡（半年卡）」；学员账号自动开通（账号=姓名、初始密码 123），不再手工录入登录手机号。
 *  v1.4.0：所属教练可多选（一名学员可同时指派多名教练），编辑时可在原归属基础上增减。
 *  v1.5.0：新增「课程时间」——选每周固定上的班级，选课后课程结束系统自动签到扣课时（V5.0 需求文档） */
import { modalWidth } from '@/utils/responsive'
import { useEffect, useState } from 'react'
import { DatePicker, Form, Input, InputNumber, Modal, Radio, Select, Typography, message } from 'antd'
import dayjs, { Dayjs } from 'dayjs'
import { studentApi } from '@/api/students'
import { scheduleApi } from '@/api/system'
import { classLabel } from '@/components/Timetable'
import { useDictStore } from '@/stores/dict'
import { useAuthStore } from '@/stores/auth'
import type { Coach, ScheduleClass, Student, StudentSave } from '@/types'

const { Text } = Typography

interface FormValues {
  name: string
  parentPhone: string
  /** 学员卡号（v1.6.0，选填） */
  cardNo?: string
  /** 性别（v1.6.0，选填） */
  gender?: string
  project: string
  unlimited: boolean
  lessonCount?: number
  registrationPrice: number
  expireDate: Dayjs
  lessonType: string
  /** 教练新增时不填（服务端固定为本人） */
  coachIds?: number[]
  /** 固定班级（v1.5.0「课程时间」）；空数组表示不选班 */
  classIds?: number[]
  remark?: string
}

export default function StudentFormModal(props: {
  open: boolean
  student: Student | null // null = 新增
  coaches: Coach[]
  onCancel: () => void
  onSaved: () => void
}) {
  const { student, coaches, onCancel, onSaved } = props
  const dict = useDictStore()
  const role = useAuthStore((s) => s.user?.role)
  const isCoach = role === 'COACH'
  const [form] = Form.useForm<FormValues>()
  const isEdit = student !== null
  // 可选的班级（启用中的；教练拿到的是自己教的班）
  const [classes, setClasses] = useState<ScheduleClass[]>([])

  useEffect(() => {
    if (!props.open) return
    scheduleApi
      .options()
      .then((opts) => {
        setClasses(opts)
        // 已停用的班不在选项里：编辑时只保留还选得到的，免得下拉框显示成裸数字
        if (isEdit && student) {
          const pickable = new Set(opts.map((c) => String(c.classId)))
          form.setFieldValue('classIds', (student.classes ?? []).filter((c) => pickable.has(String(c.classId))).map((c) => c.classId))
        }
      })
      .catch(() => undefined)
    if (student) {
      form.setFieldsValue({
        name: student.name,
        parentPhone: student.parentPhone,
        cardNo: student.cardNo ?? undefined,
        gender: student.gender ?? undefined,
        project: student.project ?? undefined,
        unlimited: student.unlimited,
        lessonCount: student.unlimited ? undefined : student.lessonCount,
        // 后端 VO 的价格是字符串（"1680.00"，为保留两位小数展示）；表单校验按 number 走，
        // 必须转成数字回填，否则 { type: 'number' } 校验必不过——每次编辑都得重输价格才能保存（v2.2.1）
        registrationPrice: Number(student.registrationPrice),
        // 导入的历史学员可能没有到期时间/项目/课时类型：留空待补，保存时按必填校验
        expireDate: student.expireDate ? dayjs(student.expireDate) : undefined,
        lessonType: student.lessonType ?? undefined,
        // 老数据只有一名主教练：接口会给 coachIds；拿不到时退回 coachId。released 学员（无教练）为空数组，须重新指派
        coachIds: student.coachIds?.length ? student.coachIds : student.coachId ? [student.coachId] : [],
        classIds: (student.classes ?? []).map((c) => c.classId),
        remark: student.remark,
      })
    } else {
      form.resetFields()
      // 默认值对齐单机版 StudentDialog：课时 10、价格 0、到期 +3 月（PRD 4.3）
      form.setFieldsValue({
        unlimited: false,
        lessonCount: 10,
        registrationPrice: 0,
        expireDate: dayjs().add(3, 'month'),
        project: dict.projects[0]?.label,
        lessonType: dict.lessonTypes[0]?.label,
        classIds: [],
      })
    }
  }, [props.open, student, form, dict, isEdit])

  const unlimited = Form.useWatch('unlimited', form) ?? false

  const onFinish = async (values: FormValues) => {
    const data: StudentSave = {
      name: values.name.trim(),
      parentPhone: values.parentPhone.trim(),
      cardNo: values.cardNo?.trim() || null,
      gender: values.gender || null,
      project: values.project,
      unlimited: values.unlimited,
      // 不限次卡没有课时余额，不传课时数量（服务端记 0）
      lessonCount: values.unlimited ? null : values.lessonCount,
      expireDate: values.expireDate.format('YYYY-MM-DD'),
      lessonType: values.lessonType,
      registrationPrice: values.registrationPrice,
      // 教练新增学员时不传，服务端把所属教练固定为本人
      coachIds: values.coachIds,
      classIds: values.classIds ?? [],
      remark: values.remark?.trim() ?? '',
    }
    try {
      if (isEdit && student) {
        await studentApi.update(student.id, data)
        message.success('学员已更新')
      } else {
        await studentApi.create(data)
        message.success(
          `学员已添加。学员端登录账号为「${data.name}」（重名时自动加序号，见列表「学员账号」列），初始密码 123`,
          6,
        )
      }
      onSaved()
    } catch {
      /* 拦截器已提示 */
    }
  }

  return (
    <Modal
      open={props.open}
      title={isEdit ? `编辑学员 - ${student?.name}` : '新增学员'}
      onCancel={onCancel}
      onOk={() => form.submit()}
      width={modalWidth(520)}
      destroyOnClose
    >
      <Form form={form} layout="vertical" onFinish={onFinish}>
        <Form.Item
          name="name" label="姓名 *"
          rules={[
            { required: true, whitespace: true, message: '姓名不能为空' },
            { max: 48, message: '姓名不能超过 48 个字' },
          ]}
        >
          <Input maxLength={48} placeholder="必填" />
        </Form.Item>
        <Form.Item
          name="parentPhone" label="家长联系方式 *"
          rules={[{ required: true, message: '家长联系方式不能为空' }]}
        >
          <Input maxLength={20} placeholder="手机/座机" />
        </Form.Item>
        <Form.Item name="cardNo" label="学员卡号" rules={[{ max: 50, message: '卡号不能超过 50 个字符' }]}>
          <Input maxLength={50} placeholder="选填，旧系统实体卡号" />
        </Form.Item>
        <Form.Item name="gender" label="性别">
          <Select
            allowClear
            placeholder="选填"
            options={[{ label: '男', value: '男' }, { label: '女', value: '女' }]}
          />
        </Form.Item>
        <Form.Item name="project" label="学习项目 *" rules={[{ required: true }]}>
          <Select options={dict.projects.map((p) => ({ label: p.label, value: p.label }))} />
        </Form.Item>
        <Form.Item
          name="unlimited" label="卡类型 *"
          extra="不限次卡（半年卡）：签到只记出勤、不扣课时，课时处只显示到期时间"
          rules={[{ required: true }]}
        >
          <Radio.Group
            onChange={(e) => {
              // 新增时按卡类型给出惯例有效期：课时卡 +3 月、半年卡 +6 月；编辑时不改动已有到期时间
              if (isEdit) return
              form.setFieldValue('expireDate', dayjs().add(e.target.value ? 6 : 3, 'month'))
            }}
            options={[
              { label: '课时卡', value: false },
              { label: '不限次卡（半年卡）', value: true },
            ]}
          />
        </Form.Item>
        {!unlimited && (
          <Form.Item
            name="lessonCount" label="课时数量 *"
            rules={[
              { required: true, message: '课时数量不能为空' },
              { type: 'number', min: 0, message: '课时不能为负数' },
            ]}
            extra="按 0.5 递增（课时=上课小时数，如 10.5）"
          >
            <InputNumber min={0} max={9999} step={0.5} style={{ width: '100%' }} />
          </Form.Item>
        )}
        <Form.Item
          name="registrationPrice" label="报名价格（元）*"
          rules={[{ required: true, message: '报名价格不能为空' }, { type: 'number', min: 0 }]}
        >
          <InputNumber min={0} max={999999} precision={2} style={{ width: '100%' }} />
        </Form.Item>
        <Form.Item name="expireDate" label="到期时间 *" rules={[{ required: true, message: '到期时间不能为空' }]}>
          <DatePicker style={{ width: '100%' }} format="YYYY-MM-DD" />
        </Form.Item>
        <Form.Item name="lessonType" label="课时类型 *" rules={[{ required: true }]}>
          <Select options={dict.lessonTypes.map((t) => ({ label: t.label, value: t.label }))} />
        </Form.Item>
        {isCoach ? (
          // 教练不知道自己的教练档案 ID，也不需要选：服务端把所属教练固定为本人
          <Form.Item label="所属教练 *" extra="教练新增的学员固定归属本人">
            <Text strong>{useAuthStore.getState().user?.realName ?? '本人'}</Text>
          </Form.Item>
        ) : (
          <Form.Item
            name="coachIds" label="所属教练 *"
            extra="可多选：一名学员可同时指派多名教练，每名教练都能在「我的学员」里看到并给该学员消课。至少保留一名教练。"
            rules={[{ required: true, message: '请至少选择一名教练' }]}
          >
            <Select
              mode="multiple"
              placeholder="请选择教练"
              maxTagCount="responsive"
              optionFilterProp="label"
              options={coaches.map((c) => ({ label: c.name, value: c.id }))}
            />
          </Form.Item>
        )}
        <Form.Item
          name="classIds" label="课程时间"
          extra="选课后，学员每周按这个时间上课，课程结束后系统自动签到并扣课时；约课时只能调到课表里已有的班级。可多选，也可以先不选"
        >
          <Select
            mode="multiple"
            placeholder={classes.length ? '请选择班级' : '还没有排课，请先在「排课」里新增'}
            disabled={classes.length === 0}
            maxTagCount="responsive"
            optionFilterProp="label"
            options={classes.map((c) => ({ label: classLabel(c), value: c.classId }))}
          />
        </Form.Item>
        <Form.Item name="remark" label="备注">
          <Input.TextArea rows={2} maxLength={500} placeholder="选填" />
        </Form.Item>
      </Form>
      <Text type="secondary" style={{ fontSize: 12 }}>
        学员端账号自动开通：登录账号为学员姓名（重名自动加序号），初始密码 123；修改姓名后账号同步更新。
      </Text>
    </Modal>
  )
}
