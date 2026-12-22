/** 教练管理（PRD FR-04 / 4.4）：教练账号 CRUD + 停用 + 学员指派。
 *  v1.4.0：点教练姓名看详情（今日课程 / 当月消课 / 续费 / 所属学员）；指派可在原归属上增减（一名学员可多名教练）；
 *  超管可删除教练（需超管登录密码），名下学员全部释放并在学员管理里标蓝色。
 *  v1.5.0：数据按分馆隔离——分馆长只看本馆教练；超管看全部，分馆多于一个时可按分馆筛选、新建教练时指定分馆 */
import { modalWidth } from '@/utils/responsive'
import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Button, Checkbox, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Typography, message,
} from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import { coachApi, studentApi } from '@/api/students'
import { branchApi } from '@/api/system'
import { useAuthStore } from '@/stores/auth'
import { NO_COACH_COLOR, NO_COACH_LABEL, coachIdsOf, hasNoCoach } from '@/utils/constants'
import { fmtDateTime } from '@/utils/format'
import { mobileColumns, useIsMobile } from '@/utils/responsive'
import PageCard from '@/components/PageCard'
import SuperPasswordModal from '@/components/SuperPasswordModal'
import CoachDetailDrawer from './CoachDetailDrawer'
import type { AccountDeleteResult, Branch, Coach, Student } from '@/types'

const { Text } = Typography

interface CoachForm {
  name: string
  phone: string
  initialPassword?: string
  remark?: string
  /** 所属分馆（v1.5.0，仅超管；不传取超管自己的分馆） */
  branchId?: number
}

export default function Coaches() {
  const isSuper = useAuthStore((s) => s.user?.role) === 'SUPER_ADMIN'
  const [rows, setRows] = useState<Coach[]>([])
  const [loading, setLoading] = useState(false)
  const [formOpen, setFormOpen] = useState(false)
  const [form] = Form.useForm<CoachForm>()
  const [keyword, setKeyword] = useState('')
  // 超管按分馆筛选（v1.5.0）；只有一个分馆时不显示
  const [branchId, setBranchId] = useState<number | undefined>()
  const [branches, setBranches] = useState<Branch[]>([])
  const isMobile = useIsMobile()

  useEffect(() => {
    if (isSuper) branchApi.list().then(setBranches).catch(() => undefined)
  }, [isSuper])

  // 教练详情（v1.4.0）
  const [detail, setDetail] = useState<Coach | null>(null)
  // 超管删除（v1.4.0）
  const [deleting, setDeleting] = useState<Coach | null>(null)

  // 学员指派（PRD 4.4 规则 3）：勾选状态必须是组件 state —— 此前用模块级变量保存，改了不会触发重渲染，
  // 表格勾选框因此一直显示未选中（点确认却又成功），这就是需求文档里的 Bug 1
  const [assignOpen, setAssignOpen] = useState(false)
  const [students, setStudents] = useState<Student[]>([])
  const [assignCoachId, setAssignCoachId] = useState<number | null>(null)
  /** 勾选 = 确认后归属该教练的学员（打开时按当前归属回显） */
  const [assignSelected, setAssignSelected] = useState<number[]>([])
  const [assignKeyword, setAssignKeyword] = useState('')
  const [assignNoCoachOnly, setAssignNoCoachOnly] = useState(false)
  const [assigning, setAssigning] = useState(false)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      setRows(await coachApi.list(keyword || undefined, isSuper ? branchId : undefined))
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [keyword, branchId, isSuper])

  useEffect(() => {
    load()
  }, [load])

  const openCreate = () => {
    form.resetFields()
    // 默认初始密码统一为 123456（PRD 6.5.6 规则 2）
    form.setFieldsValue({ initialPassword: '123456' })
    setFormOpen(true)
  }

  const onCreate = async (values: CoachForm) => {
    try {
      // 提示用后端实际生效的密码，不用表单值（此前改过表单值时提示的密码登不上，QA D-7）
      const created = await coachApi.create({ ...values, name: values.name.trim(), phone: values.phone.trim() })
      message.success(`教练已创建，登录手机号：${values.phone.trim()}，初始密码：${created.initialPassword}（请线下告知教练）`)
      setFormOpen(false)
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const toggleStatus = async (coach: Coach) => {
    try {
      await coachApi.update(coach.id, {
        name: coach.name,
        phone: coach.phone,
        remark: coach.remark,
      }, coach.status === 1 ? 0 : 1)
      message.success(coach.status === 1 ? '教练已停用（名下学员可改派其他教练）' : '教练已启用')
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  /** 某教练当前名下的学员 ID */
  const membersOf = (coachId: number, pool: Student[] = students) =>
    pool.filter((s) => coachIdsOf(s).includes(coachId)).map((s) => s.id)

  const openAssign = async (coach: Coach) => {
    setAssignCoachId(coach.id)
    setAssignKeyword('')
    setAssignNoCoachOnly(false)
    try {
      const data = await studentApi.listAll()
      setStudents(data)
      setAssignSelected(membersOf(coach.id, data))
      setAssignOpen(true)
    } catch {
      /* 拦截器已提示 */
    }
  }

  const changeAssignCoach = (coachId: number) => {
    setAssignCoachId(coachId)
    setAssignSelected(membersOf(coachId))
  }

  const assignTarget = rows.find((c) => c.id === assignCoachId)

  /** 确认指派：与打开时的归属做差，新增的走指派、取消的走移除（v1.4.0 起指派是累加式，不再覆盖原教练） */
  const doAssign = async () => {
    if (!assignCoachId) {
      message.info('请先选择要指派给哪位教练')
      return
    }
    const before = new Set(membersOf(assignCoachId))
    const after = new Set(assignSelected)
    const add = [...after].filter((id) => !before.has(id))
    const remove = [...before].filter((id) => !after.has(id))
    if (add.length === 0 && remove.length === 0) {
      message.info('勾选没有变动')
      return
    }
    setAssigning(true)
    try {
      if (add.length > 0) await studentApi.assignCoach(add, assignCoachId)
      if (remove.length > 0) await studentApi.unassignCoach(remove, assignCoachId)
      const parts = [
        add.length > 0 ? `新增指派 ${add.length} 名` : '',
        remove.length > 0 ? `取消归属 ${remove.length} 名` : '',
      ].filter(Boolean)
      message.success(`${assignTarget?.name ?? ''}的学员归属已更新：${parts.join('，')}`)
      setAssignOpen(false)
      load()
    } catch {
      /* 拦截器已提示 */
    } finally {
      setAssigning(false)
    }
  }

  const doDelete = async (password: string) => {
    if (!deleting) return false
    const res: AccountDeleteResult = await coachApi.remove(deleting.id, password)
    setDeleting(null)
    setDetail(null)
    load()
    Modal.success({
      title: `已删除教练账号 ${res.realName}`,
      content: (
        <div>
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
        </div>
      ),
    })
    return true
  }

  const columns: ColumnsType<Coach> = [
    {
      // 点姓名看教练详情（v1.4.0）
      title: '姓名', dataIndex: 'name', width: 100,
      render: (v: string, r) => <Button type="link" size="small" style={{ padding: 0 }} onClick={() => setDetail(r)}>{v}</Button>,
    },
    { title: '登录手机号', dataIndex: 'phone', width: 130 },
    ...(isSuper
      ? [{
          title: '分馆', dataIndex: 'branchId', width: 90, ellipsis: true,
          render: (v: number | null | undefined) => branches.find((b) => String(b.id) === String(v ?? ''))?.name ?? '-',
        } as ColumnsType<Coach>[number]]
      : []),
    {
      title: '名下学员', dataIndex: 'studentCount', width: 90,
      render: (v: number, r) => (
        <Button type="link" size="small" style={{ padding: 0 }} onClick={() => setDetail(r)}>{v} 人</Button>
      ),
    },
    {
      title: '状态', dataIndex: 'status', width: 90,
      render: (s: number) => (s === 1 ? <Tag color="green">在职</Tag> : <Tag color="red">停用</Tag>),
    },
    { title: '备注', dataIndex: 'remark', ellipsis: true },
    { title: '创建时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    {
      title: '操作', key: 'op', width: isMobile ? 220 : 230,
      render: (_, r) => (
        <Space size={4} wrap={isMobile}>
          <Button type="link" size="small" onClick={() => openAssign(r)}>学员指派</Button>
          <Popconfirm
            title={r.status === 1 ? '停用该教练账号？' : '重新启用该教练？'}
            description={r.status === 1 ? '停用后无法登录；名下学员可改派其他教练（PRD 4.4）' : undefined}
            onConfirm={() => toggleStatus(r)}
          >
            <Button type="link" size="small" danger={r.status === 1}>
              {r.status === 1 ? '停用' : '启用'}
            </Button>
          </Popconfirm>
          {/* 删除仅超管可用，需输入超管登录密码；「停用」保留 */}
          {isSuper && <Button type="link" size="small" danger onClick={() => setDeleting(r)}>删除</Button>}
        </Space>
      ),
    },
  ]

  const assignRows = useMemo(() => {
    const kw = assignKeyword.trim()
    return students.filter((s) => {
      if (assignNoCoachOnly && !hasNoCoach(s)) return false
      if (!kw) return true
      return s.name.includes(kw) || s.parentPhone.includes(kw)
    })
  }, [students, assignKeyword, assignNoCoachOnly])

  /** 只归属这一名教练的学员不能取消勾选：每名学员至少保留一名教练（服务端同样拦截） */
  const soleCoach = (s: Student) => {
    const ids = coachIdsOf(s)
    return ids.length === 1 && ids[0] === assignCoachId
  }

  return (
    <PageCard
      title="教练管理"
      tools={
        <>
          <Input.Search size="small" style={{ width: 160 }} placeholder="姓名/手机号" allowClear onSearch={setKeyword} />
          {isSuper && branches.length > 1 && (
            <Select
              size="small"
              style={{ width: 120 }}
              placeholder="全部分馆"
              allowClear
              value={branchId}
              onChange={setBranchId}
              options={branches.map((b) => ({ label: b.name, value: b.id }))}
            />
          )}
          <Button size="small" icon={<ReloadOutlined />} onClick={load}>刷新</Button>
          <Button size="small" type="primary" icon={<PlusOutlined />} onClick={openCreate}>新建教练</Button>
        </>
      }
    >
      <Table
        rowKey="id"
        size="middle"
        loading={loading}
        columns={isMobile ? mobileColumns(columns) : columns}
        dataSource={rows}
        pagination={false}
        // 手机窄屏才横向滚动，桌面保持列宽自适应
        scroll={isMobile ? { x: 900 } : undefined}
      />
      <Text type="secondary" style={{ marginTop: 8, display: 'inline-block' }}>
        教练账号创建后下发初始密码，可直接登录使用；教练登录仅能查看所带学员（数据范围隔离，PRD 3.2）。
        点教练姓名可查看今日课程、当月消课、续费记录与所属学员。
      </Text>

      <Modal
        open={formOpen}
        title="新建教练账号"
        onCancel={() => setFormOpen(false)}
        onOk={() => form.submit()}
        destroyOnClose
      >
        <Form form={form} layout="vertical" onFinish={onCreate}>
          <Form.Item name="name" label="教练姓名 *" rules={[{ required: true, message: '姓名不能为空' }]}>
            <Input maxLength={50} />
          </Form.Item>
          <Form.Item
            name="phone" label="登录手机号 *"
            rules={[{ required: true, message: '手机号不能为空' }, { pattern: /^1\d{10}$/, message: '请输入 11 位手机号' }]}
          >
            <Input maxLength={11} />
          </Form.Item>
          <Form.Item
            name="initialPassword" label="初始密码 *"
            extra="创建时下发给教练，可直接登录使用（PRD 3.3 规则 2）"
            rules={[{ required: true, message: '初始密码不能为空' }]}
          >
            <Input.Password />
          </Form.Item>
          {/* 必选（v1.5.0 补充）：超管建的教练要明确挂到哪个分馆，不选会落进总馆 */}
          {isSuper && (
            <Form.Item name="branchId" label="所属分馆 *" rules={[{ required: true, message: '请选择分馆' }]}>
              <Select placeholder="请选择分馆" options={branches.filter((b) => b.status === 1).map((b) => ({ label: b.name, value: b.id }))} />
            </Form.Item>
          )}
          <Form.Item name="remark" label="备注">
            <Input.TextArea rows={2} maxLength={200} />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        open={assignOpen}
        title="学员指派"
        onCancel={() => setAssignOpen(false)}
        onOk={doAssign}
        confirmLoading={assigning}
        okText="确认指派"
        width={modalWidth(680)}
        destroyOnClose
      >
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Space wrap>
            <Text>指派给：</Text>
            <Select
              style={{ width: 140 }}
              value={assignCoachId ?? undefined}
              onChange={changeAssignCoach}
              options={rows.filter((c) => c.status === 1).map((c) => ({ label: c.name, value: c.id }))}
            />
            <Input.Search
              size="small" style={{ width: 180 }} placeholder="姓名 / 电话" allowClear
              onSearch={setAssignKeyword}
            />
            <Checkbox
              checked={assignNoCoachOnly}
              onChange={(e) => setAssignNoCoachOnly(e.target.checked)}
            >
              只看未设置教练的学员
            </Checkbox>
          </Space>
          <Text type="secondary" style={{ fontSize: 12 }}>
            已勾选 = 该学员归属这位教练。勾选是累加：学员原有的其他教练不变，可同时归属多名教练；
            取消勾选即移出该教练名下。
          </Text>
          <Table
            rowKey="id"
            size="small"
            dataSource={assignRows}
            columns={[
              {
                title: '姓名', dataIndex: 'name', width: 100,
                render: (v: string, r) => <Text strong style={hasNoCoach(r) ? { color: NO_COACH_COLOR } : undefined}>{v}</Text>,
              },
              { title: '项目', dataIndex: 'project', width: 90 },
              {
                title: '当前教练', dataIndex: 'coachName', ellipsis: true,
                render: (v: string | null, r) => (
                  <Space size={4}>
                    {hasNoCoach(r)
                      ? <Text style={{ color: NO_COACH_COLOR }}>{NO_COACH_LABEL}</Text>
                      : v ?? '-'}
                    {soleCoach(r) && <Text type="secondary" style={{ fontSize: 12 }}>（仅此一名，不能取消）</Text>}
                  </Space>
                ),
              },
            ]}
            pagination={{ pageSize: 8, size: 'small', showTotal: (t) => `共 ${t} 名学员` }}
            rowSelection={{
              selectedRowKeys: assignSelected,
              preserveSelectedRowKeys: true,
              onChange: (keys) => setAssignSelected(keys as number[]),
              getCheckboxProps: (r) => ({ disabled: soleCoach(r) }),
            }}
          />
        </Space>
      </Modal>

      {detail && <CoachDetailDrawer coach={detail} onClose={() => setDetail(null)} />}

      {deleting && (
        <SuperPasswordModal
          title={`删除教练账号 ${deleting.name}？`}
          description={
            <>
              删除后该教练无法登录，名下学员全部释放（没有其他教练的学员将显示为「未设置所属教练」并标蓝色，
              可重新指派），今日及之后的排课一并取消；历史消课记录保留。此操作不可恢复。
            </>
          }
          onCancel={() => setDeleting(null)}
          onConfirm={doDelete}
        />
      )}
    </PageCard>
  )
}
