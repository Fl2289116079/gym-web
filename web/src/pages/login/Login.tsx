/** 登录页（PRD FR-01）：手机号 + 密码，登录后按角色跳转 */
import { useState } from 'react'
import { Button, Card, Form, Input, message } from 'antd'
import { UserOutlined, LockOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import type { Role } from '@/types'

interface LoginForm {
  username: string
  password: string
}

/** 按角色跳转（PRD 4.1 规则 1）：分管长/超管→看板；教练→消课签到；学员→H5 首页 */
function homeOf(role: Role): string {
  switch (role) {
    case 'STUDENT':
      return '/h5/home'
    case 'COACH':
      return '/consume'
    default:
      return '/'
  }
}

export default function Login() {
  const [loading, setLoading] = useState(false)
  const navigate = useNavigate()
  const setAuth = useAuthStore((s) => s.setAuth)

  const onFinish = async (values: LoginForm) => {
    setLoading(true)
    try {
      const result = await authApi.login(values.username.trim(), values.password)
      setAuth(result.token, {
        userId: result.userId,
        realName: result.realName,
        role: result.role,
        username: result.username,
        mustChangePwd: result.mustChangePwd,
      })
      // 首次登录强制修改初始密码（PRD 3.3 规则 2）
      if (result.mustChangePwd) {
        message.info('首次登录请先修改初始密码')
        navigate('/password', { replace: true })
        return
      }
      message.success(`欢迎，${result.realName}`)
      navigate(homeOf(result.role), { replace: true })
    } catch {
      // 错误提示已由 request 拦截器统一处理（锁定提示等后端返回）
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
        background: 'linear-gradient(135deg, #F5F5F7 0%, #E8F2FF 100%)',
      }}
    >
      <Card style={{ width: 380, borderRadius: 12 }} title={null}>
        <div style={{ textAlign: 'center', marginBottom: 24 }}>
          <div style={{ fontSize: 20, fontWeight: 700, color: '#1D1D1F' }}>
            跆拳道馆销课签到管理系统
          </div>
          <div style={{ fontSize: 13, color: '#86868B', marginTop: 6 }}>
            馆长 / 教练 / 学员统一登录入口
          </div>
        </div>
        <Form<LoginForm> onFinish={onFinish} size="large">
          <Form.Item
            name="username"
            rules={[
              { required: true, message: '请输入手机号' },
              { pattern: /^1\d{10}$/, message: '请输入 11 位手机号' },
            ]}
          >
            <Input prefix={<UserOutlined />} placeholder="手机号" maxLength={11} autoComplete="username" />
          </Form.Item>
          <Form.Item name="password" rules={[{ required: true, message: '请输入密码' }]}>
            <Input.Password prefix={<LockOutlined />} placeholder="密码" autoComplete="current-password" />
          </Form.Item>
          <Form.Item style={{ marginBottom: 8 }}>
            <Button type="primary" htmlType="submit" loading={loading} block style={{ height: 44 }}>
              登 录
            </Button>
          </Form.Item>
        </Form>
        <div style={{ fontSize: 12, color: '#86868B', textAlign: 'center' }}>
          连续 5 次失败将锁定 15 分钟；忘记密码请联系分管长重置
        </div>
      </Card>
    </div>
  )
}
