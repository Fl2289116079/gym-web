/** 超管删除账号的二次确认（v1.4.0）：须输入当前登录的超管密码，防止误点 */
import { useState, type ReactNode } from 'react'
import { Alert, Form, Input, Modal, Typography } from 'antd'

export default function SuperPasswordModal(props: {
  title: string
  /** 这次操作会造成什么（不可恢复的影响要写明） */
  description: ReactNode
  onCancel: () => void
  /** 返回 true 表示已完成（调用方自行关闭弹窗）；接口报错时异常抛出，弹窗保留，提示由拦截器给出 */
  onConfirm: (password: string) => Promise<boolean>
}) {
  const [form] = Form.useForm<{ password: string }>()
  const [submitting, setSubmitting] = useState(false)

  const submit = async () => {
    let password: string
    try {
      ({ password } = await form.validateFields())
    } catch {
      return
    }
    setSubmitting(true)
    try {
      if (await props.onConfirm(password)) form.resetFields()
    } catch {
      /* 拦截器已提示：密码不对时留在弹窗里重输 */
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Modal
      open
      title={props.title}
      okText="确认删除"
      okButtonProps={{ danger: true }}
      confirmLoading={submitting}
      onOk={submit}
      onCancel={props.onCancel}
      destroyOnClose
    >
      <Alert type="warning" showIcon message={props.description} style={{ marginBottom: 16 }} />
      <Form form={form} layout="vertical" onFinish={submit}>
        <Form.Item name="password" label="超管登录密码" rules={[{ required: true, message: '请输入登录密码' }]}>
          <Input.Password autoFocus autoComplete="new-password" placeholder="输入当前登录的超管密码以确认" />
        </Form.Item>
      </Form>
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        只是想暂时不让其登录时，请改用「停用」。
      </Typography.Text>
    </Modal>
  )
}
