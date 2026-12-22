/** 课时调整对话框（PRD FR-06 / 4.6）：原因必填 + 留痕 + 禁负数 */
import { modalWidth } from '@/utils/responsive'
import { useEffect, useState } from 'react'
import { Alert, Form, Input, InputNumber, Modal, message } from 'antd'
import { studentApi } from '@/api/students'
import type { Student } from '@/types'

interface AdjustForm {
  delta: number
  reason: string
}

export default function AdjustModal(props: { student: Student; onCancel: () => void; onSaved: () => void }) {
  const { student, onCancel, onSaved } = props
  const [form] = Form.useForm<AdjustForm>()
  const [loading, setLoading] = useState(false)
  const [result, setResult] = useState<{ delta: number; afterCount: number } | null>(null)

  useEffect(() => {
    form.resetFields()
    setResult(null)
  }, [student, form])

  const onFinish = async (values: AdjustForm) => {
    if (values.delta === 0) {
      message.warning('调整课时数不能为 0')
      return
    }
    // 调整后不得为负（PRD 4.6 规则 2；服务端同样校验）
    if (student.lessonCount + values.delta < 0) {
      message.error(`调整后课时为负数（${student.lessonCount} + ${values.delta}），不允许`)
      return
    }
    setLoading(true)
    try {
      const saved = await studentApi.adjust(student.id, values.delta, values.reason.trim())
      setResult({ delta: values.delta, afterCount: saved.afterCount })
      message.success(`已调整 ${values.delta > 0 ? '+' : ''}${values.delta} 课时`)
      onSaved()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  return (
    <Modal
      open
      title={`调整课时 - ${student.name}`}
      onCancel={onCancel}
      onOk={() => form.submit()}
      confirmLoading={loading}
      width={modalWidth(420)}
      destroyOnClose
    >
      <Alert
        type="info"
        style={{ marginBottom: 16 }}
        message={`${student.name} ｜ 当前剩余 ${student.lessonCount} 课时`}
      />
      <Form form={form} layout="vertical" onFinish={onFinish}>
        <Form.Item
          name="delta" label="调整课时数（±）*"
          extra="正数增加，负数扣减；按 0.5 递增（如 +1.5、-1）；调整后不得为负数"
          rules={[{ required: true, message: '请输入调整课时数' }, { type: 'number' }]}
        >
          <InputNumber step={0.5} style={{ width: '100%' }} placeholder="如 1.5 或 -1" />
        </Form.Item>
        <Form.Item
          name="reason" label="调整原因 *"
          extra="必填并写入留痕（如：活动赠送、扣错更正），留痕不可篡改（PRD 4.6）"
          rules={[{ required: true, message: '调整原因不能为空' }]}
        >
          <Input.TextArea rows={2} maxLength={100} placeholder="如：活动赠送 / 扣错更正" />
        </Form.Item>
      </Form>
      {result && (
        <Alert
          type="success"
          message="调整成功"
          description={`已调整 ${result.delta > 0 ? '+' : ''}${result.delta} 课时，当前剩余：${result.afterCount} 课时`}
        />
      )}
    </Modal>
  )
}
