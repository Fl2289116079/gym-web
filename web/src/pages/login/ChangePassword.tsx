/** 修改密码页（PRD 3.3 规则 2 / FR-01 规则 4） */
import { useState } from 'react'
import { Button, Card, Form, Input, message } from 'antd'
import { useNavigate } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'

interface PwdForm {
  oldPassword: string
  newPassword: string
  confirm: string
}

/** 后端 ChangePasswordDTO.confirmPassword 字段名 */

export default function ChangePassword() {
  const [loading, setLoading] = useState(false)
  const navigate = useNavigate()
  const { user } = useAuthStore()

  const onFinish = async (values: PwdForm) => {
    setLoading(true)
    try {
      await authApi.changePassword(values.oldPassword, values.newPassword, values.confirm)
      message.success('密码修改成功，请重新登录')
      useAuthStore.getState().clear()
      navigate('/login', { replace: true })
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }

  return (
    <div
      style={{
        minHeight: '100vh',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        background: '#F5F5F7',
      }}
    >
      <Card style={{ width: 380 }} title={user?.mustChangePwd ? '首次登录：请修改初始密码' : '修改密码'}>
        <Form<PwdForm> layout="vertical" onFinish={onFinish}>
          <Form.Item name="oldPassword" label="原密码" rules={[{ required: true, message: '请输入原密码' }]}>
            <Input.Password />
          </Form.Item>
          <Form.Item
            name="newPassword"
            label="新密码"
            rules={[
              { required: true, message: '请输入新密码' },
              { min: 6, message: '密码至少 6 位（PRD 4.1 规则 6）' },
            ]}
          >
            <Input.Password />
          </Form.Item>
          <Form.Item
            name="confirm"
            label="确认新密码"
            dependencies={['newPassword']}
            rules={[
              { required: true, message: '请再次输入新密码' },
              ({ getFieldValue }) => ({
                validator: (_, value) =>
                  !value || getFieldValue('newPassword') === value
                    ? Promise.resolve()
                    : Promise.reject(new Error('两次输入的密码不一致')),
              }),
            ]}
          >
            <Input.Password />
          </Form.Item>
          <Button type="primary" htmlType="submit" loading={loading} block>
            保存并重新登录
          </Button>
        </Form>
      </Card>
    </div>
  )
}
