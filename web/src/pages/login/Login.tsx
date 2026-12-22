/** 登录页（PRD FR-01）：账号 + 密码，登录后按角色跳转。
 *  v1.2.0：输入框「手机号」改为「账号」——教练/分馆长/超管用手机号，学员用姓名登录 */
import { useState } from 'react'
import { Button, Card, Form, Input, message } from 'antd'
import { UserOutlined, LockOutlined, AimOutlined, SunOutlined, MoonOutlined } from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import type { Role } from '@/types'

interface LoginForm {
  username: string
  password: string
}

/** 按角色跳转（PRD 4.1 规则 1）：分馆长/超管→看板；教练→工作台（v6.0 需求文档，原为消课页）；学员→H5 首页 */
function homeOf(role: Role): string {
  switch (role) {
    case 'STUDENT':
      return '/h5/home'
    default:
      return '/'
  }
}

export default function Login() {
  const [loading, setLoading] = useState(false)
  const navigate = useNavigate()
  const setAuth = useAuthStore((s) => s.setAuth)
  // 深浅色（v2.0.0，PRD 5.1）：登录页跟管理端共用一个偏好
  const dark = useThemeStore((s) => s.mode) === 'dark'
  const toggleTheme = useThemeStore((s) => s.toggle)

  const onFinish = async (values: LoginForm) => {
    setLoading(true)
    try {
      const result = await authApi.login(values.username.trim(), values.password)
      setAuth(result.token, {
        userId: result.userId,
        realName: result.realName,
        role: result.role,
        username: result.username,
        coachId: result.coachId,
      })
      message.success(`欢迎，${result.realName}`)
      navigate(homeOf(result.role), { replace: true })
    } catch {
      // 错误提示已由 request 拦截器统一处理（锁定提示等后端返回）
    } finally {
      setLoading(false)
    }
  }

  return (
    // v2.0.0 视觉（PRD 5.1）：柔和蓝紫渐变背景 + 动态漂移光斑，白卡片大圆角软阴影
    <div
      className="fill-viewport login-bg"
      style={{
        padding: 16,
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
      }}
    >
      {/* 动态光斑：缓慢漂移缩放（22–34 秒循环），垫在卡片底下；减弱动态效果时静止 */}
      <span className="login-blob login-blob-a" aria-hidden />
      <span className="login-blob login-blob-b" aria-hidden />
      <span className="login-blob login-blob-c" aria-hidden />
      {/* 深浅色切换：固定右上角，登录前就能选好主题 */}
      <Button
        type="text"
        aria-label="切换深浅色"
        title={dark ? '切换为浅色' : '切换为深色'}
        icon={dark ? <SunOutlined /> : <MoonOutlined />}
        onClick={toggleTheme}
        style={{ position: 'absolute', top: 16, right: 16 }}
      />
      <Card
        style={{
          width: 400,
          maxWidth: '100%',
          borderRadius: 16,
          // 深色下用黑基投影（白基投影在暗底上发灰、几乎看不见）
          boxShadow: dark
            ? '0 8px 24px rgba(0, 0, 0, 0.40), 0 24px 64px rgba(0, 0, 0, 0.50)'
            : '0 8px 24px rgba(38, 46, 82, 0.06), 0 24px 64px rgba(38, 46, 82, 0.10)',
        }}
        styles={{ body: { padding: '32px 28px 24px' } }}
        title={null}
      >
        <div style={{ textAlign: 'center', marginBottom: 28 }}>
          <span className="logo-chip" style={{ width: 48, height: 48, fontSize: 22, borderRadius: 14, marginBottom: 14 }}>
            <AimOutlined />
          </span>
          {/* 标题不写死颜色：跟随主题正文字色（深浅色自动切换） */}
          <div style={{ fontSize: 22, fontWeight: 700, whiteSpace: 'nowrap' }}>
            教务统一管理系统
          </div>
          <div style={{ fontSize: 13, color: '#8A8FA3', marginTop: 6 }}>
            馆长 / 教练 / 学员统一登录入口
          </div>
        </div>
        <Form<LoginForm> onFinish={onFinish} size="large">
          <Form.Item
            name="username"
            rules={[{ required: true, message: '请输入账号' }, { max: 50, message: '账号长度不能超过 50 位' }]}
          >
            <Input prefix={<UserOutlined />} placeholder="账号" maxLength={50} autoComplete="username" />
          </Form.Item>
          <Form.Item name="password" rules={[{ required: true, message: '请输入密码' }]}>
            <Input.Password prefix={<LockOutlined />} placeholder="密码" autoComplete="current-password" />
          </Form.Item>
          <Form.Item style={{ marginBottom: 12 }}>
            <Button
              type="primary"
              htmlType="submit"
              loading={loading}
              block
              style={{ height: 44, fontWeight: 600, boxShadow: '0 6px 16px rgba(79, 107, 237, 0.35)' }}
            >
              登 录
            </Button>
          </Form.Item>
        </Form>
        <div style={{ fontSize: 12, color: '#8A8FA3', textAlign: 'center' }}>
          连续 5 次失败将锁定 15 分钟；忘记密码请联系分馆长重置
        </div>
      </Card>
    </div>
  )
}
