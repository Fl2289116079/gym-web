/** 账号管理（PRD FR-13 / 4.12）：超管管分管长；分管长管教练/学员账号 + 重置密码 */
import { useCallback, useEffect, useState } from 'react'
import {
  Button, Form, Input, Modal, Popconfirm, Radio, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { accountApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { fmtDateTime } from '@/utils/format'
import { mobileColumns, useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import { ROLE_LABEL, type Account, type Role } from '@/types'

const { Text } = Typography

interface AccountForm {
  username: string
  realName: string
  role: Role
  initialPassword: string
}

export default function SystemUsers() {
  const me = useAuthStore((s) => s.user)
  const isSuper = me?.role === 'SUPER_ADMIN'
  const [rows, setRows] = useState<Account[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [pageNum, setPageNum] = useState(1)
  const [roleFilter, setRoleFilter] = useState<Role | ''>('')
  const [keyword, setKeyword] = useState('')
  const [createOpen, setCreateOpen] = useState(false)
  const [form] = Form.useForm<AccountForm>()
  const isMobile = useIsMobile()

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await accountApi.list(roleFilter, pageNum, 20, keyword || undefined)
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [roleFilter, pageNum, keyword])

  useEffect(() => {
    load()
  }, [load])

  /** 新建角色选项：超管可建分管长；分管长建教练/学员（PRD 3.2） */
  const creatableRoles: Role[] = isSuper ? ['BRANCH_ADMIN', 'COACH', 'STUDENT'] : ['COACH', 'STUDENT']

  const openCreate = () => {
    form.resetFields()
    form.setFieldsValue({
      role: creatableRoles[0],
      // 默认初始密码统一为 123456（PRD 6.5.6 规则 2）
      initialPassword: '123456',
    })
    setCreateOpen(true)
  }

  const onCreate = async (values: AccountForm) => {
    try {
      await accountApi.create(values)
      message.success(`账号已创建，初始密码：${values.initialPassword}（请线下告知本人）`)
      setCreateOpen(false)
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const toggleStatus = async (acc: Account) => {
    try {
      await accountApi.setStatus(acc.userId, acc.status === 1 ? 0 : 1)
      message.success(acc.status === 1 ? '账号已停用' : '账号已启用')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const resetPassword = async (acc: Account) => {
    const pwd = Math.random().toString(36).slice(2, 8)
    try {
      await accountApi.resetPassword(acc.userId, pwd)
      Modal.success({
        title: '密码已重置',
        content: `${acc.realName} 的新密码：${pwd}，请线下转告`,
      })
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<Account> = [
    { title: '账号（手机号）', dataIndex: 'username', width: 130 },
    { title: '姓名', dataIndex: 'realName', width: 100 },
    { title: '角色', dataIndex: 'role', width: 100, render: (r: Role) => ROLE_LABEL[r] },
    {
      title: '状态', dataIndex: 'status', width: 90,
      render: (s: number) => (s === 1 ? <Tag color="green">启用</Tag> : <Tag color="red">停用</Tag>),
    },
    { title: '最后登录', dataIndex: 'lastLoginAt', width: 160, render: (v: string | null) => (v ? fmtDateTime(v) : '-') },
    { title: '创建时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    {
      title: '操作', key: 'op', width: 180,
      render: (_, acc) => (
        <Space size={4}>
          <Button type="link" size="small" onClick={() => resetPassword(acc)}>重置密码</Button>
          <Popconfirm
            title={acc.status === 1 ? '停用该账号？' : '启用该账号？'}
            description={acc.status === 1 ? '停用后无法登录，数据保留（PRD 3.3 规则 5）' : undefined}
            onConfirm={() => toggleStatus(acc)}
          >
            <Button type="link" size="small" danger={acc.status === 1}>
              {acc.status === 1 ? '停用' : '启用'}
            </Button>
          </Popconfirm>
        </Space>
      ),
    },
  ]

  const pagination: TablePaginationConfig = {
    current: pageNum,
    pageSize: 20,
    total,
    showTotal: (t) => `共 ${t} 个账号`,
    onChange: setPageNum,
  }

  return (
    <PageCard
      title="账号管理"
      tools={
        <>
          <Select
            size="small"
            style={{ width: 110 }}
            placeholder="角色"
            allowClear
            value={roleFilter || undefined}
            onChange={(v) => { setRoleFilter(v ?? ''); setPageNum(1) }}
            options={(isSuper ? (['SUPER_ADMIN', 'BRANCH_ADMIN', 'COACH', 'STUDENT'] as Role[]) : (['COACH', 'STUDENT'] as Role[]))
              .map((r) => ({ label: ROLE_LABEL[r], value: r }))}
          />
          <Input.Search size="small" style={{ width: 150 }} placeholder="姓名/手机号" allowClear onSearch={(v) => { setKeyword(v); setPageNum(1) }} />
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          <Button size="small" type="primary" icon={<PlusOutlined />} onClick={openCreate}>新建账号</Button>
        </>
      }
    >
      <Table
        rowKey="userId"
        size="middle"
        loading={loading}
        columns={isMobile ? mobileColumns(columns) : columns}
        dataSource={rows}
        pagination={pagination}
        // 手机窄屏才横向滚动，桌面保持列宽自适应
        scroll={isMobile ? { x: 920 } : undefined}
      />
      <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
        {isSuper
          ? '超级管理员可创建与管理分管长账号（PRD 3.2）；日常业务一般不使用超管账号'
          : '分管长可管理本馆教练员与学员账号的开通、停用与密码重置'}
      </Text>

      <Modal
        open={createOpen}
        title="新建账号"
        onCancel={() => setCreateOpen(false)}
        onOk={() => form.submit()}
        destroyOnClose
      >
        <Form form={form} layout="vertical" onFinish={onCreate}>
          <Form.Item
            name="username" label="登录手机号 *"
            rules={[{ required: true, message: '手机号不能为空' }, { pattern: /^1\d{10}$/, message: '请输入 11 位手机号' }]}
          >
            <Input maxLength={11} />
          </Form.Item>
          <Form.Item name="realName" label="姓名 *" rules={[{ required: true, message: '姓名不能为空' }]}>
            <Input maxLength={50} />
          </Form.Item>
          <Form.Item name="role" label="角色 *" rules={[{ required: true }]}>
            <Radio.Group
              options={creatableRoles.map((r) => ({ label: ROLE_LABEL[r], value: r }))}
            />
          </Form.Item>
          <Form.Item
            name="initialPassword" label="初始密码 *"
            extra="创建时下发给本人，可直接登录使用（PRD 3.3 规则 2）"
            rules={[{ required: true, message: '初始密码不能为空' }]}
          >
            <Input.Password />
          </Form.Item>
        </Form>
      </Modal>
    </PageCard>
  )
}
