/** 学员新增/编辑表单（PRD 4.3 学员档案字段表） */
import { useEffect } from 'react'
import { DatePicker, Form, Input, InputNumber, Modal, Select, message } from 'antd'
import dayjs, { Dayjs } from 'dayjs'
import { studentApi } from '@/api/students'
import { useDictStore } from '@/stores/dict'
import type { Coach, Student, StudentSave } from '@/types'

interface FormValues {
  name: string
  birthDate: Dayjs
  parentPhone: string
  accountPhone?: string
  project: string
  lessonCount: number
  registrationPrice: number
  expireDate: Dayjs
  lessonType: string
  coachId?: number | null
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
  const [form] = Form.useForm<FormValues>()
  const isEdit = student !== null

  useEffect(() => {
    if (!props.open) return
    if (student) {
      form.setFieldsValue({
        name: student.name,
        birthDate: dayjs(student.birthDate),
        parentPhone: student.parentPhone,
        accountPhone: student.accountPhone ?? undefined,
        project: student.project,
        lessonCount: student.lessonCount,
        registrationPrice: student.registrationPrice,
        expireDate: dayjs(student.expireDate),
        lessonType: student.lessonType,
        coachId: student.coachId ?? undefined,
        remark: student.remark,
      })
    } else {
      form.resetFields()
      // 默认值对齐单机版 StudentDialog：课时 10、价格 0、到期 +3 月（PRD 4.3）
      form.setFieldsValue({
        lessonCount: 10,
        registrationPrice: 0,
        birthDate: dayjs('2015-01-01'),
        expireDate: dayjs().add(3, 'month'),
        project: dict.projects[0]?.label,
        lessonType: dict.lessonTypes[0]?.label,
      })
    }
  }, [props.open, student, form, dict])

  const onFinish = async (values: FormValues) => {
    const data: StudentSave = {
      name: values.name.trim(),
      birthDate: values.birthDate.format('YYYY-MM-DD'),
      parentPhone: values.parentPhone.trim(),
      accountPhone: values.accountPhone?.trim() || null,
      project: values.project,
      lessonCount: values.lessonCount,
      expireDate: values.expireDate.format('YYYY-MM-DD'),
      lessonType: values.lessonType,
      registrationPrice: values.registrationPrice,
      coachId: values.coachId ?? null,
      remark: values.remark?.trim() ?? '',
    }
    try {
      if (isEdit) {
        await studentApi.update(student.id, data)
        message.success('学员已更新')
      } else {
        await studentApi.create(data)
        message.success('学员已添加')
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
      width={520}
      destroyOnClose
    >
      <Form form={form} layout="vertical" onFinish={onFinish}>
        <Form.Item name="name" label="姓名 *" rules={[{ required: true, message: '姓名不能为空' }]}>
          <Input maxLength={50} placeholder="必填" />
        </Form.Item>
        <Form.Item name="birthDate" label="出生年月 *" rules={[{ required: true, message: '出生年月不能为空' }]}>
          <DatePicker style={{ width: '100%' }} format="YYYY-MM-DD" />
        </Form.Item>
        <Form.Item
          name="parentPhone" label="家长联系方式 *"
          rules={[{ required: true, message: '家长联系方式不能为空' }]}
        >
          <Input maxLength={20} placeholder="手机/座机" />
        </Form.Item>
        <Form.Item
          name="accountPhone" label="学员登录手机号"
          extra="留空则不开通学员端账号（PRD 4.3）"
          rules={[{ pattern: /^1\d{10}$/, message: '请输入 11 位手机号' }]}
        >
          <Input maxLength={11} placeholder="选填，用于家长登录学员端" />
        </Form.Item>
        <Form.Item name="project" label="学习项目 *" rules={[{ required: true }]}>
          <Select options={dict.projects.map((p) => ({ label: p.label, value: p.label }))} />
        </Form.Item>
        <Form.Item
          name="lessonCount" label="课时数量 *"
          rules={[{ required: true, message: '课时数量不能为空' }, { type: 'integer', min: 0, message: '课时必须是非负整数' }]}
        >
          <InputNumber min={0} max={9999} style={{ width: '100%' }} />
        </Form.Item>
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
        <Form.Item name="coachId" label="所属教练">
          <Select
            allowClear
            placeholder="未分配"
            options={coaches.map((c) => ({ label: c.name, value: c.id }))}
          />
        </Form.Item>
        <Form.Item name="remark" label="备注">
          <Input.TextArea rows={2} maxLength={200} placeholder="选填" />
        </Form.Item>
      </Form>
    </Modal>
  )
}
