/** 增加积分对话框（PRD FR-15 / 4.13 规则 3）：只增不减，备注选填 */
import { useEffect, useState } from 'react'
import { Alert, Form, Input, InputNumber, Modal, message } from 'antd'
import { studentApi } from '@/api/students'
import type { PointAddResult, Student } from '@/types'

interface PointAddForm {
  points: number
  remark?: string
}

export default function PointAddModal(props: {
  student: Student
  current: number
  onCancel: () => void
  onSaved: (result: PointAddResult) => void
}) {
  const { student, current, onCancel, onSaved } = props
  const [form] = Form.useForm<PointAddForm>()
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    form.resetFields()
  }, [student, form])

  const onFinish = async (values: PointAddForm) => {
    setLoading(true)
    try {
      const saved = await studentApi.addPoints(student.id, values.points, values.remark?.trim() ?? '')
      message.success(`已为 ${saved.name} 增加 ${saved.delta} 积分，当前余额 ${saved.after}`)
      onSaved(saved)
    } catch {
      /* 拦截器已提示（含教练操作非所带学员的 403） */
    } finally {
      setLoading(false)
    }
  }

  return (
    <Modal
      open
      title={`增加积分 - ${student.name}`}
      onCancel={onCancel}
      onOk={() => form.submit()}
      okText="确认增加"
      confirmLoading={loading}
      width={420}
      destroyOnClose
    >
      <Alert type="info" style={{ marginBottom: 16 }} message={`${student.name} ｜ 当前积分 ${current}`} />
      <Form form={form} layout="vertical" onFinish={onFinish}>
        <Form.Item
          name="points" label="增加积分"
          extra="只能增加，不能扣减；每次增加都会记入积分记录"
          rules={[{ required: true, message: '请输入增加的积分数量' }, { type: 'integer', min: 1, max: 100000 }]}
        >
          <InputNumber style={{ width: '100%' }} min={1} max={100000} precision={0} placeholder="如 50" />
        </Form.Item>
        <Form.Item name="remark" label="备注" extra="选填，如：比赛获奖、活动奖励">
          <Input.TextArea rows={2} maxLength={100} placeholder="选填" />
        </Form.Item>
      </Form>
    </Modal>
  )
}
