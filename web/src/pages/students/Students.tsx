/** 学员管理 / 我的学员（PRD FR-03）：列表筛选 + 预警着色 + 全部操作。
 *  v1.2.0：不限次卡、学员账号列（姓名即账号）、教练可新增学员、存量学员一键开通账号。
 *  v1.5.0：数据按分馆隔离——分馆长只看本馆学员；超管看全部，分馆多于一个时可按分馆筛选 */
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Button, Card, Checkbox, Input, Popconfirm, Select, Space, Table,
  Tag, Typography, message,
} from 'antd'
import type { ColumnsType, TablePaginationConfig } from 'antd/es/table'
import { PlusOutlined, ReloadOutlined, UploadOutlined } from '@ant-design/icons'
import { useSearchParams } from 'react-router-dom'
import { coachApi, studentApi } from '@/api/students'
import { branchApi } from '@/api/system'
import { useDictStore } from '@/stores/dict'
import { useAuthStore } from '@/stores/auth'
import { getAlerts, alertRowStyle, useThreshold } from '@/utils/alert'
import { NO_COACH_COLOR, NO_COACH_LABEL, hasNoCoach } from '@/utils/constants'
import { fmtDate } from '@/utils/format'
import { mobileColumns, useIsMobile } from '@/utils/responsive'
import { useIsTouchDevice } from '@/utils/device'
import { useThemeStore } from '@/stores/theme'
import type { Branch, Coach, Student } from '@/types'
import StudentFormModal from './StudentFormModal'
import StudentDetailDrawer from './StudentDetailDrawer'
import StudentImportModal from './StudentImportModal'
import StudentCardList from './StudentCardList'
import RenewModal from './RenewModal'
import AdjustModal from './AdjustModal'

const { Text } = Typography

/** 档案增删改、续费、开通账号仅分馆长/超管（PRD 3.2 权限矩阵）；教练只放开了「新增学员」 */
function isManager(role?: string): boolean {
  return role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
}

/** 不限次学员没有课时数字，课时处显示标签 */
function LessonCell({ student }: { student: Student }) {
  return student.unlimited ? <Tag color="purple">不限次</Tag> : <Text strong>{student.lessonCount}</Text>
}

export default function Students() {
  const role = useAuthStore((s) => s.user?.role)
  const manager = isManager(role)
  const dict = useDictStore()
  const isMobile = useIsMobile()
  // 触屏设备 = 移动端形态：卡片列表替代表格（PRD V2.9 附录 C），消灭 1300+px 的横向滚动
  const isTouch = useIsTouchDevice()
  const dark = useThemeStore((s) => s.mode) === 'dark'
  const threshold = useThreshold()
  const [searchParams, setSearchParams] = useSearchParams()
  const alertParam = searchParams.get('alertOnly') === '1'

  const [rows, setRows] = useState<Student[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(false)
  const [query, setQuery] = useState<{ project?: string; keyword?: string; alertOnly?: boolean; branchId?: number }>(() => ({
    alertOnly: alertParam || undefined,
  }))
  // 超管按分馆筛选（v1.5.0）；只有一个分馆时不显示
  const isSuper = role === 'SUPER_ADMIN'
  const [branches, setBranches] = useState<Branch[]>([])
  const [pageNum, setPageNum] = useState(1)
  const [pageSize, setPageSize] = useState(20)
  const [coaches, setCoaches] = useState<Coach[]>([])

  // 跟随路由参数（工作台「在册学员数」/「预警学员数」卡片跳转）
  useEffect(() => {
    setQuery((q) => {
      const nextAlert = alertParam || undefined
      if (Boolean(q.alertOnly) === Boolean(nextAlert)) return q
      return { ...q, alertOnly: nextAlert }
    })
    setPageNum(1)
  }, [alertParam])

  const [formOpen, setFormOpen] = useState(false)
  const [editing, setEditing] = useState<Student | null>(null)
  const [detail, setDetail] = useState<Student | null>(null)
  const [renewTarget, setRenewTarget] = useState<Student | null>(null)
  const [adjustTarget, setAdjustTarget] = useState<Student | null>(null)
  const [importOpen, setImportOpen] = useState(false)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await studentApi.list({ ...query, pageNum, pageSize })
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [query, pageNum, pageSize])

  useEffect(() => {
    if (!dict.loaded) dict.load().catch(() => undefined)
    load()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [load])

  // 教练列表只用于管理侧的表单下拉。/coaches 对教练是 403，教练页（「我的学员」）不请求它，
  // 否则一点开就弹「无权限执行该操作，请联系馆长」
  const branchId = isSuper ? query.branchId : undefined
  useEffect(() => {
    if (!manager) {
      setCoaches([])
      return
    }
    coachApi.list(undefined, branchId).then(setCoaches).catch(() => undefined)
  }, [manager, branchId])

  useEffect(() => {
    if (isSuper) branchApi.list().then(setBranches).catch(() => undefined)
  }, [isSuper])

  /** 预警统计（PRD 4.3：底部统计行），与行着色同一口径 */
  const alertCount = useMemo(
    () => rows.filter((r) => {
      const f = getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited)
      return f.expired || f.lowLesson || f.nearExpire
    }).length,
    [rows, threshold],
  )

  const openForm = (student: Student | null) => {
    setEditing(student)
    setFormOpen(true)
    // 管理侧打开表单时补一次教练列表（新增学员「所属教练」必填）
    if (manager) coachApi.list().then(setCoaches).catch(() => undefined)
  }

  const openAccount = async (r: Student) => {
    try {
      const res = await studentApi.openAccount(r.id)
      message.success(`已开通学员端账号：${res.username}，初始密码 ${res.initialPassword}（请告知家长）`)
      load()
    } catch {
      /* 拦截器已提示 */
    }
  }

  const columns: ColumnsType<Student> = [
    {
      // 教练账号被删除后释放出来的学员没有所属教练，姓名标蓝色（v1.4.0）
      title: '姓名', dataIndex: 'name', width: 90,
      render: (v: string, r) => <Text strong style={hasNoCoach(r) ? { color: NO_COACH_COLOR } : undefined}>{v}</Text>,
    },
    { title: '家长电话', dataIndex: 'parentPhone', width: 120 },
    // v1.6.0 起项目/课时类型/到期时间可为空（导入的历史学员留空，等续费或编辑档案时补）
    { title: '项目', dataIndex: 'project', width: 100, render: (v: string | null) => v || '-' },
    { title: '剩余课时', dataIndex: 'lessonCount', width: 85, render: (_: number, r) => <LessonCell student={r} /> },
    { title: '积分', dataIndex: 'pointCount', width: 70, render: (v: number) => v ?? 0 },
    { title: '到期时间', dataIndex: 'expireDate', width: 105, render: (v: string | null, r) => renderExpire(v, r) },
    { title: '课时类型', dataIndex: 'lessonType', width: 95, render: (v: string | null) => v || '-' },
    ...(isSuper
      ? [{
          title: '分馆', dataIndex: 'branchId', width: 90, ellipsis: true,
          render: (v: number | null | undefined) => branches.find((b) => String(b.id) === String(v ?? ''))?.name ?? '-',
        } as ColumnsType<Student>[number]]
      : []),
    {
      // 学员可归属多名教练（v1.4.0），姓名用「、」拼接；没有教练时蓝色显示「未设置」
      title: '所属教练', dataIndex: 'coachName', width: 110, ellipsis: true,
      render: (v: string | null, r) => (
        hasNoCoach(r)
          ? <Text style={{ color: NO_COACH_COLOR }}>{NO_COACH_LABEL}</Text>
          : v ?? '-'
      ),
    },
    {
      // 账号=学员姓名（重名带序号）；后端 non_null 序列化会省略空字段 → 前端可能拿到 undefined，须用 ==null 判空
      title: '学员账号', key: 'account', width: manager ? 150 : 120,
      render: (_, r) => {
        if (r.accountStatus == null) {
          return manager ? (
            <Space size={0}>
              <Tag>未开通</Tag>
              <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); openAccount(r) }}>开通</Button>
            </Space>
          ) : (
            <Tag>未开通</Tag>
          )
        }
        return (
          <Space size={4}>
            <Text style={{ fontSize: 12 }}>{r.accountName ?? ''}</Text>
            {r.accountStatus === 1 ? <Tag color="green">启用</Tag> : <Tag color="red">停用</Tag>}
          </Space>
        )
      },
    },
    {
      title: '预警', key: 'alert', width: 120,
      render: (_, r) => {
        const flags = getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited)
        const tags: React.ReactNode[] = []
        if (!r.unlimited) {
          if (r.lessonCount <= 0) tags.push(<Tag key="none">无课时</Tag>)
          else if (flags.lowLesson) tags.push(<Tag key="low" color="orange">课时少</Tag>)
        }
        if (flags.nearExpire) tags.push(<Tag key="near" color="volcano">临到期</Tag>)
        if (flags.expired) tags.push(<Tag key="exp" color="red">已到期</Tag>)
        return tags.length ? tags : '-'
      },
    },
    { title: '备注', dataIndex: 'remark', ellipsis: true },
    {
      // 手机窄屏：按钮折成两行、列宽收窄（mobileColumns 会取消右侧固定）
      title: '操作', key: 'op', width: isMobile ? (manager ? 160 : 60) : 250, fixed: 'right',
      render: (_, r) => (
        /* e.stopPropagation()：防止操作按钮点击冒泡到整行 onClick 误开详情抽屉 */
        <Space size={4} wrap={isMobile}>
          <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setDetail(r) }}>详情</Button>
          {manager && (
            <>
              <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); openForm(r) }}>编辑</Button>
              <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setRenewTarget(r) }}>续费</Button>
              {/* 不限次学员没有课时余额，不做课时调整（服务端同样拦截） */}
              {!r.unlimited && (
                <Button type="link" size="small" onClick={(e) => { e.stopPropagation(); setAdjustTarget(r) }}>调整</Button>
              )}
              {/* Popconfirm 气泡挂在 body 上，但确认/取消按钮的点击事件仍沿 React 组件树冒泡到整行 onRow onClick，
                  会意外弹出学员详情抽屉（v1.7.1 修复：整个气泡交互拦在包裹层，不再冒泡） */}
              <span onClick={(e) => e.stopPropagation()}>
                <Popconfirm
                  title="确认归档该学员？"
                  description={`姓名：${r.name}｜项目：${r.project}｜剩余课时：${r.unlimited ? '不限次' : r.lessonCount}。归档后默认列表不再显示，历史消课与续费记录完整保留。`}
                  okText="确认归档"
                  okButtonProps={{ danger: true }}
                  onConfirm={async () => {
                    await studentApi.archive(r.id)
                    message.success('学员已归档')
                    load()
                  }}
                >
                  <Button type="link" size="small" danger onClick={(e) => e.stopPropagation()}>删除</Button>
                </Popconfirm>
              </span>
            </>
          )}
        </Space>
      ),
    },
  ]

  // 整行预警着色（PRD 4.3 规则 5）：通过 onRow 注入样式
  function renderExpire(v: string | null, r: Student): React.ReactNode {
    const flags = getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited)
    return flags.expired ? <Text type="danger">{fmtDate(v)}</Text> : fmtDate(v)
  }

  /** 归档（卡片列表用）：表格内联 Popconfirm 的同款逻辑提出来共用 */
  const archiveStudent = async (r: Student) => {
    await studentApi.archive(r.id)
    message.success('学员已归档')
    load()
  }

  const pagination: TablePaginationConfig = {
    current: pageNum,
    pageSize,
    total,
    showSizeChanger: !isTouch,
    showTotal: isTouch ? undefined : (t) => `共 ${t} 条`,
    simple: isTouch || undefined,
    onChange: (p, s) => { setPageNum(p); setPageSize(s) },
  }

  return (
    <Card
      title={role === 'COACH' ? '我的学员' : '学员管理'}
      extra={<Text type="secondary">共 {total} 名学员 | {alertCount} 名预警</Text>}
    >
      <Space wrap style={{ marginBottom: 16 }}>
        {/* 触屏设备搜索框独占一行（100% 宽），其余控件在下一行折行 */}
        <Input.Search
          style={{ width: isTouch ? '100%' : 220 }}
          placeholder="姓名 / 电话"
          allowClear
          onSearch={(v) => { setQuery((q) => ({ ...q, keyword: v })); setPageNum(1) }}
        />
        <Select
          style={{ width: 120 }}
          placeholder="项目"
          allowClear
          value={query.project}
          onChange={(v) => { setQuery((q) => ({ ...q, project: v })); setPageNum(1) }}
          options={[{ label: '全部', value: '' }, ...dict.projects.map((p) => ({ label: p.label, value: p.label }))]}
        />
        {isSuper && branches.length > 1 && (
          <Select
            style={{ width: 120 }}
            placeholder="全部分馆"
            allowClear
            value={query.branchId}
            onChange={(v) => { setQuery((q) => ({ ...q, branchId: v })); setPageNum(1) }}
            options={branches.map((b) => ({ label: b.name, value: b.id }))}
          />
        )}
        <Checkbox
          checked={Boolean(query.alertOnly)}
          onChange={(e) => {
            const checked = e.target.checked
            setQuery((q) => ({ ...q, alertOnly: checked || undefined }))
            setSearchParams(checked ? { alertOnly: '1' } : {}, { replace: true })
            setPageNum(1)
          }}
        >
          仅显示预警学员
        </Checkbox>
        <Button icon={<ReloadOutlined />} onClick={() => { dict.load().catch(() => undefined); load() }}>刷新</Button>
        {/* 教练也可新增学员（v1.2.0）：所属教练固定为本人 */}
        <Button type="primary" icon={<PlusOutlined />} onClick={() => openForm(null)}>新增学员</Button>
        {/* 表格导入学员（v1.4.0）：仅管理侧，先下载空白模板再上传 */}
        {manager && <Button icon={<UploadOutlined />} onClick={() => setImportOpen(true)}>导入学员</Button>}
      </Space>

      {isTouch ? (
        <StudentCardList
          rows={rows}
          loading={loading}
          manager={manager}
          pagination={pagination}
          onDetail={setDetail}
          onEdit={openForm}
          onRenew={setRenewTarget}
          onAdjust={setAdjustTarget}
          onArchive={archiveStudent}
          onOpenAccount={openAccount}
        />
      ) : (
        <Table
          rowKey="id"
          size="middle"
          loading={loading}
          columns={isMobile ? mobileColumns(columns) : columns}
          dataSource={rows}
          pagination={pagination}
          onRow={(r) => ({
            onClick: () => setDetail(r),
            onDoubleClick: () => setDetail(r),
            style: {
              cursor: 'pointer',
              ...alertRowStyle(getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited), r.lessonCount, r.unlimited, dark),
            },
          })}
          scroll={{ x: manager ? 1340 : 1290 }}
        />
      )}

      {formOpen && (
        <StudentFormModal
          open
          student={editing}
          coaches={coaches}
          onCancel={() => setFormOpen(false)}
          onSaved={() => { setFormOpen(false); load() }}
        />
      )}

      {detail && <StudentDetailDrawer student={detail} onClose={() => setDetail(null)} onSaved={load} />}

      {renewTarget && (
        <RenewModal student={renewTarget} onCancel={() => setRenewTarget(null)} onSaved={() => { setRenewTarget(null); load() }} />
      )}

      {adjustTarget && (
        <AdjustModal student={adjustTarget} onCancel={() => setAdjustTarget(null)} onSaved={() => { setAdjustTarget(null); load() }} />
      )}

      {/* 超管导入时选目标分馆；分馆长不传 branches，固定本馆 */}
      {importOpen && (
        <StudentImportModal
          branches={isSuper ? branches.filter((b) => b.status === 1) : []}
          onCancel={() => setImportOpen(false)}
          onImported={load}
        />
      )}
    </Card>
  )
}
