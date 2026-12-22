/** 账号管理（PRD FR-13 / 4.12）：账号列表、启停、重置密码；超管可创建分馆长账号。
 *  v1.2.0：教练账号在「教练管理」创建、学员账号随新增学员自动开通（账号=姓名、初始密码 123），
 *  这里不再手工建这两类账号（原「新建账号」因前后端字段不匹配实际不可用）；学员账号重置密码统一重置为 123。
 *  v1.4.0：超管可删除账号（需输入超管登录密码；「停用」保留）——教练账号会释放名下学员，学员账号只收回登录。
 *  v1.5.0：数据按分馆隔离，超管新建分馆长时指定所辖分馆 */
import { useCallback, useEffect, useState } from 'react'
import {
  Button, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { accountApi } from '@/api/auth'
import { branchApi } from '@/api/system'
import { useAuthStore } from '@/stores/auth'
import { NO_COACH_COLOR } from '@/utils/constants'
import { fmtDateTime } from '@/utils/format'
import { mobileColumns, useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import SuperPasswordModal from '@/components/SuperPasswordModal'
import { ROLE_LABEL, type Account, type AccountDeleteResult, type Branch, type Role } from '@/types'

const { Text } = Typography

interface AccountForm {
  username: string
  realName: string
  initialPassword: string
  /** 所辖分馆（v1.5.0） */
  branchId?: number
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
  const [deleting, setDeleting] = useState<Account | null>(null)
  const [form] = Form.useForm<AccountForm>()
  const isMobile = useIsMobile()
  // 分馆多于一个时，新建分馆长要选所辖分馆（v1.5.0）
  const [branches, setBranches] = useState<Branch[]>([])

  useEffect(() => {
    if (isSuper) branchApi.list().then(setBranches).catch(() => undefined)
  }, [isSuper])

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

  const openCreate = () => {
    form.resetFields()
    // 默认初始密码统一为 123456（PRD 6.5.6 规则 2）
    form.setFieldsValue({ initialPassword: '123456' })
    setCreateOpen(true)
  }

  const onCreate = async (values: AccountForm) => {
    try {
      const created = await accountApi.create({
        username: values.username.trim(),
        realName: values.realName.trim(),
        password: values.initialPassword,
        branchId: values.branchId,
      })
      message.success(`分馆长账号 ${created.username} 已创建，初始密码：${created.initialPassword}（请线下告知本人）`)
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
    // 学员账号统一重置为 123（PRD 3.3 规则 1）；其余角色下发 6 位随机密码
    const isStudent = acc.role === 'STUDENT'
    const pwd = isStudent ? '123' : Math.random().toString(36).slice(2, 8)
    try {
      await accountApi.resetPassword(acc.userId, pwd)
      Modal.success({
        title: '密码已重置',
        content: isStudent
          ? `${acc.realName} 的登录账号为「${acc.username}」，密码已重置为 123（请告知家长）`
          : `${acc.realName} 的新密码：${pwd}，请线下转告`,
      })
    } catch {
      /* 拦截器已提示 */
    }
  }

  /** 超管删除账号（v1.4.0）：密码在 SuperPasswordModal 里输入；超管账号自身不可删 */
  const doDelete = async (password: string) => {
    if (!deleting) return false
    const acc = deleting
    const res: AccountDeleteResult = await accountApi.remove(acc.userId, password)
    setDeleting(null)
    load()
    Modal.success({
      title: `已删除${ROLE_LABEL[acc.role]}账号 ${acc.realName}`,
      content: (
        <div>
          {acc.role === 'COACH' ? (
            <>
              {(res.releasedStudents ?? 0) > 0 && (
                <p style={{ margin: '0 0 4px' }}>
                  已释放名下 {res.releasedStudents} 名学员的归属
                  {(res.noCoachStudents ?? 0) > 0 && (
                    <>，其中 <Text strong style={{ color: NO_COACH_COLOR }}>{res.noCoachStudents} 名</Text>现在没有所属教练（学员管理里标蓝色，可重新指派）</>
                  )}
                  。
                </p>
              )}
              {(res.cancelledSchedules ?? 0) > 0 && (
                <p style={{ margin: '0 0 4px' }}>已取消今日及之后的 {res.cancelledSchedules} 节排课。</p>
              )}
              <p style={{ margin: 0 }}>该教练经手的历史消课与积分记录保留。</p>
            </>
          ) : acc.role === 'STUDENT' ? (
            <p style={{ margin: 0 }}>
              该学员已不能登录学员端；学员档案与消课、续费、积分记录全部保留。
              需要恢复登录时，在「学员管理」里点该学员的「开通」即可重新开通账号。
            </p>
          ) : (
            <p style={{ margin: 0 }}>该账号已不能登录，其经手的续费、消课等历史记录保留。</p>
          )}
        </div>
      ),
    })
    return true
  }

  const columns: ColumnsType<Account> = [
    { title: '账号', dataIndex: 'username', width: 150 },
    { title: '姓名', dataIndex: 'realName', width: 100 },
    { title: '角色', dataIndex: 'role', width: 100, render: (r: Role) => ROLE_LABEL[r] },
    {
      title: '状态', dataIndex: 'status', width: 90,
      render: (s: number) => (s === 1 ? <Tag color="green">启用</Tag> : <Tag color="red">停用</Tag>),
    },
    { title: '最后登录', dataIndex: 'lastLoginAt', width: 160, render: (v: string | null) => (v ? fmtDateTime(v) : '-') },
    { title: '创建时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    {
      title: '操作', key: 'op', width: isMobile ? 160 : 240,
      render: (_, acc) => (
        <Space size={4} wrap={isMobile}>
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
          {/* 删除仅超管可用，且不能删超管账号；需输入超管登录密码 */}
          {isSuper && acc.role !== 'SUPER_ADMIN' && (
            <Button type="link" size="small" danger onClick={() => setDeleting(acc)}>删除</Button>
          )}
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
          <Input.Search size="small" style={{ width: 150 }} placeholder="姓名/账号" allowClear onSearch={(v) => { setKeyword(v); setPageNum(1) }} />
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          {/* 只有超管在这里建号（分馆长账号）；教练、学员账号各有入口 */}
          {isSuper && <Button size="small" type="primary" icon={<PlusOutlined />} onClick={openCreate}>新建分馆长账号</Button>}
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
        scroll={isMobile ? { x: 1000 } : undefined}
      />
      <Text type="secondary" style={{ display: 'block', marginTop: 8 }}>
        {isSuper
          ? '超级管理员可在这里创建、删除分馆长与教练、学员账号（删除需输入超管登录密码）：删除教练会释放其名下学员，删除学员账号只收回登录、档案保留；教练账号在「教练管理」创建，学员账号在新增学员时自动开通（账号=姓名，初始密码 123），学员账号重置密码统一重置为 123'
          : '分馆长可管理本馆教练员与学员账号的停用与密码重置；教练账号在「教练管理」创建，学员账号在新增学员时自动开通（账号=姓名，初始密码 123），学员账号重置密码统一重置为 123'}
      </Text>

      <Modal
        open={createOpen}
        title="新建分馆长账号"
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
          {/* 必选（v1.5.0 补充）：此前只有一个分馆时隐藏，账号会悄悄落进总馆、看得到全部历史数据 */}
          {isSuper && (
            <Form.Item
              name="branchId" label="所辖分馆 *"
              extra="分馆长登录后只看得到这个分馆的学员、教练和积分等数据；要让新馆长从空数据开始，先在「分馆管理」建新分馆再选它"
              rules={[{ required: true, message: '请选择分馆' }]}
            >
              <Select placeholder="请选择分馆" options={branches.filter((b) => b.status === 1).map((b) => ({ label: b.name, value: b.id }))} />
            </Form.Item>
          )}
          <Form.Item
            name="initialPassword" label="初始密码 *"
            extra="默认 123456，可修改（至少 6 位）；创建时下发给本人，可直接登录使用（PRD 3.3 规则 2）"
            rules={[
              { required: true, message: '初始密码不能为空' },
              { min: 6, max: 32, message: '初始密码长度为 6–32 位' },
            ]}
          >
            <Input.Password />
          </Form.Item>
        </Form>
      </Modal>

      {deleting && (
        <SuperPasswordModal
          title={`删除${ROLE_LABEL[deleting.role]}账号 ${deleting.realName}？`}
          description={
            deleting.role === 'COACH'
              ? '删除后该教练无法登录，名下学员全部释放（没有其他教练的学员将显示为「未设置所属教练」并标蓝色，可重新指派），今日及之后的排课一并取消；历史消课记录保留。此操作不可恢复。'
              : deleting.role === 'STUDENT'
                ? '删除后该学员不能再登录学员端；学员档案与消课、续费、积分记录全部保留，需要时可在学员管理里重新开通账号。'
                : '删除后该账号无法登录，其经手的续费、消课等历史记录保留。此操作不可恢复。'
          }
          onCancel={() => setDeleting(null)}
          onConfirm={doDelete}
        />
      )}
    </PageCard>
  )
}
