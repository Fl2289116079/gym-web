/** 积分栏目（PRD FR-15，v1.2.0 新增独立菜单）：学员按姓名排序、可按姓名检索，点击学员查看积分余额与增减记录。
 *  v1.3.0：新增自定义快捷设置，配置后显示在积分页面，选中学员后点击即可一键增减积分。
 *  v1.5.0：数据按分馆隔离——分馆长只看本馆学员；超管看全部，分馆多于一个时可按分馆切换，列表带分馆来源。 */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, Col, Empty, Input, Row, Select, Space, Table, Tag, Typography, message, theme as antdTheme } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { SettingOutlined, SwapOutlined, ThunderboltOutlined } from '@ant-design/icons'
import { branchApi, pointsApi } from '@/api/system'
import { studentApi } from '@/api/students'
import { useAuthStore } from '@/stores/auth'
import { fmtDateTime, fmtDelta } from '@/utils/format'
import { useIsTouchDevice } from '@/utils/device'
import { NO_COACH_COLOR, NO_COACH_LABEL, POINT_COLOR, hasNoCoach } from '@/utils/constants'
import { POINT_TYPE_LABEL } from '@/types'
import type { Branch, PointLog, PointPreset, PointStudent, PointType } from '@/types'
import PointChangeModal from './PointChangeModal'
import PointPresetModal from './PointPresetModal'

const { Text } = Typography
const PAGE_SIZE = 20

export default function Points() {
  const { token } = antdTheme.useToken()
  const role = useAuthStore((s) => s.user?.role)
  const manager = role === 'SUPER_ADMIN' || role === 'BRANCH_ADMIN'
  const isSuper = role === 'SUPER_ADMIN'
  // 触屏设备学员表加最小横向宽度，避免五列在手机上挤成竖排文字（PRD V2.9）
  const isTouch = useIsTouchDevice()

  const [rows, setRows] = useState<PointStudent[]>([])
  const [total, setTotal] = useState(0)
  const [pageNum, setPageNum] = useState(1)
  const [keyword, setKeyword] = useState('')
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState<PointStudent | null>(null)
  /** 积分余额单独持有：调整后用返回值更新，不回读列表快照 */
  const [balance, setBalance] = useState(0)
  const [changeOpen, setChangeOpen] = useState(false)
  const [presetModalOpen, setPresetModalOpen] = useState(false)
  const [presets, setPresets] = useState<PointPreset[]>([])
  const [applyingPresetId, setApplyingPresetId] = useState<number | null>(null)
  const [logVersion, setLogVersion] = useState(0)
  // 超管按分馆切换（v1.5.0）；只有一个分馆时不显示
  const [branchId, setBranchId] = useState<number | undefined>()
  const [branches, setBranches] = useState<Branch[]>([])

  useEffect(() => {
    if (isSuper) branchApi.list().then(setBranches).catch(() => undefined)
  }, [isSuper])

  const branchName = (id?: number | null) => branches.find((b) => String(b.id) === String(id ?? ''))?.name

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await pointsApi.students(keyword || undefined, pageNum, PAGE_SIZE, isSuper ? branchId : undefined)
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [keyword, pageNum, branchId, isSuper])

  const loadPresets = useCallback(async () => {
    try {
      const list = await pointsApi.presets()
      setPresets(list)
    } catch {
      /* 拦截器已提示 */
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    loadPresets()
  }, [loadPresets])

  const pick = (row: PointStudent) => {
    setCurrent(row)
    setBalance(row.pointCount)
  }

  /** 增减后刷新：左侧余额、右侧余额与记录一起更新 */
  const afterChange = async (after: number) => {
    setBalance(after)
    setLogVersion((v) => v + 1)
    await load()
    if (current) setCurrent({ ...current, pointCount: after })
  }

  /** 一键应用快捷项（v1.3.0） */
  const applyPreset = async (preset: PointPreset) => {
    if (!current || applyingPresetId !== null) return
    setApplyingPresetId(preset.id)
    try {
      const saved = preset.delta > 0
        ? await studentApi.addPoints(current.studentId, preset.delta, preset.name)
        : await studentApi.deductPoints(current.studentId, Math.abs(preset.delta), preset.name)
      message.success(
        `已为 ${saved.name} 执行「${preset.name}」${preset.delta > 0 ? `+${preset.delta}` : preset.delta} 积分，当前余额 ${saved.after}`,
      )
      await afterChange(saved.after)
    } catch {
      /* 拦截器已提示（如余额不足） */
    } finally {
      setApplyingPresetId(null)
    }
  }

  const columns: ColumnsType<PointStudent> = [
    {
      title: '姓名', dataIndex: 'name', width: 110,
      render: (v: string, r) => (
        <Text strong={current?.studentId === r.studentId} style={current?.studentId === r.studentId ? { color: '#4F6BED' } : undefined}>{v}</Text>
      ),
    },
    { title: '项目', dataIndex: 'project', width: 90 },
    {
      // 学员可归属多名教练（v1.4.0）；没有教练的学员（教练账号被删除后释放）蓝色显示「未设置」
      title: '所属教练', dataIndex: 'coachName', width: 110, ellipsis: true,
      render: (v: string | null, r) => (
        hasNoCoach(r) ? <Text style={{ color: NO_COACH_COLOR }}>{NO_COACH_LABEL}</Text> : v ?? '-'
      ),
    },
    ...(isSuper
      ? [{
          title: '分馆', dataIndex: 'branchId', width: 90, ellipsis: true,
          render: (v: number | null | undefined) => branchName(v) ?? '-',
        } as ColumnsType<PointStudent>[number]]
      : []),
    {
      title: '积分', dataIndex: 'pointCount', width: 80,
      render: (v: number) => <Text strong style={{ color: POINT_COLOR }}>{v}</Text>,
    },
  ]

  return (
    <Row gutter={12}>
      <Col xs={24} lg={9}>
        <Card
          title="学员积分"
          styles={{ body: { paddingTop: 12 } }}
          extra={<Text type="secondary">共 {total} 名学员</Text>}
        >
          <Space size={8} style={{ marginBottom: 12, display: 'flex' }} wrap>
            {isSuper && branches.length > 1 && (
              <Select
                style={{ width: 120 }}
                placeholder="全部分馆"
                allowClear
                value={branchId}
                onChange={(v) => { setBranchId(v); setPageNum(1) }}
                options={branches.map((b) => ({ label: b.name, value: b.id }))}
              />
            )}
            <Input.Search
              placeholder="按学员姓名检索"
              allowClear
              style={{ flex: 1, minWidth: 160 }}
              onSearch={(v) => { setKeyword(v.trim()); setPageNum(1) }}
            />
          </Space>
          <Table
            rowKey="studentId"
            size="small"
            loading={loading}
            columns={columns}
            dataSource={rows}
            scroll={isTouch ? { x: 460 } : undefined}
            pagination={{
              current: pageNum,
              pageSize: PAGE_SIZE,
              total,
              size: 'small',
              showTotal: () => null,
              onChange: setPageNum,
            }}
            onRow={(r) => ({ onClick: () => pick(r), style: { cursor: 'pointer' } })}
            locale={{ emptyText: '没有匹配的学员' }}
          />
        </Card>
      </Col>

      <Col xs={24} lg={15}>
        <Card
          title={current ? `${current.name} 的积分` : '积分详情'}
          styles={{ body: { paddingTop: 12 } }}
          extra={
            <Space size={8}>
              {manager && (
                <Button size="small" icon={<SettingOutlined />} onClick={() => setPresetModalOpen(true)}>
                  快捷设置
                </Button>
              )}
              {current && (
                <Button type="primary" size="small" icon={<SwapOutlined />} onClick={() => setChangeOpen(true)}>
                  增加 / 扣减
                </Button>
              )}
            </Space>
          }
        >
          {!current ? (
            <Empty description="点击左侧学员，查看积分数量与增减记录" style={{ padding: '48px 0' }} />
          ) : (
            <>
              <div style={{ display: 'flex', alignItems: 'baseline', gap: 8, marginBottom: 12 }}>
                <span style={{ fontSize: 32, fontWeight: 700, color: POINT_COLOR, lineHeight: 1 }}>{balance}</span>
                <Text type="secondary">积分</Text>
                <Tag style={{ marginLeft: 8 }}>{current.project}</Tag>
              </div>

              {/* 快捷增减栏（v1.3.0）：配置后直接显示在积分页，一键增减 */}
              {(presets.length > 0 || manager) && (
                <div
                  style={{
                    background: token.colorFillQuaternary,
                    border: `1px solid ${token.colorBorderSecondary}`,
                    borderRadius: 8,
                    padding: '10px 12px',
                    marginBottom: 14,
                  }}
                >
                  <Space size={6} style={{ marginBottom: presets.length ? 8 : 0 }} wrap>
                    <ThunderboltOutlined style={{ color: POINT_COLOR }} />
                    <Text type="secondary" style={{ fontSize: 12 }}>快捷增减（点击即生效）：</Text>
                    {presets.length === 0 && (
                      <Text type="secondary" style={{ fontSize: 12 }}>
                        暂未设置快捷项，
                        <Button
                          type="link"
                          size="small"
                          style={{ padding: 0, height: 'auto', fontSize: 12 }}
                          onClick={() => setPresetModalOpen(true)}
                        >
                          立即配置
                        </Button>
                      </Text>
                    )}
                  </Space>
                  {presets.length > 0 && (
                    <Space size={8} wrap>
                      {presets.map((p) => (
                        <Button
                          key={p.id}
                          size="small"
                          danger={p.delta < 0}
                          loading={applyingPresetId === p.id}
                          disabled={applyingPresetId !== null && applyingPresetId !== p.id}
                          onClick={() => applyPreset(p)}
                        >
                          {p.name} {p.delta > 0 ? `+${p.delta}` : p.delta}
                        </Button>
                      ))}
                    </Space>
                  )}
                </div>
              )}

              <PointRecords studentId={current.studentId} version={logVersion} />
            </>
          )}
        </Card>
      </Col>

      {current && changeOpen && (
        <PointChangeModal
          studentId={current.studentId}
          studentName={current.name}
          current={balance}
          presets={presets}
          onOpenPresetSettings={manager ? () => setPresetModalOpen(true) : undefined}
          onCancel={() => setChangeOpen(false)}
          onSaved={(r) => { setChangeOpen(false); afterChange(r.after) }}
        />
      )}

      {manager && (
        <PointPresetModal
          open={presetModalOpen}
          presets={presets}
          onClose={() => setPresetModalOpen(false)}
          onChanged={loadPresets}
        />
      )}
    </Row>
  )
}

/** 右侧的增减记录（时间、类型、增减、变动后余额、操作人、备注）；version 变化时重新拉取第一页 */
function PointRecords({ studentId, version }: { studentId: number; version: number }) {
  const [rows, setRows] = useState<PointLog[]>([])
  const [total, setTotal] = useState(0)
  const [page, setPage] = useState(1)
  const [loading, setLoading] = useState(false)

  const load = (next = 1) => {
    setLoading(true)
    studentApi.pointLogs(studentId, next, 10)
      .then((d) => {
        setRows(d.list)
        setTotal(d.total)
        setPage(next)
      })
      .catch(() => undefined)
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load(1)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [studentId, version])

  const columns: ColumnsType<PointLog> = [
    { title: '时间', dataIndex: 'createdAt', width: 160, render: fmtDateTime },
    {
      title: '类型', dataIndex: 'type', width: 90,
      render: (t: PointType) => <Tag color={t === 'DAILY_REWARD' ? 'gold' : t === 'MANUAL_DEDUCT' ? 'red' : 'blue'}>{POINT_TYPE_LABEL[t] ?? t}</Tag>,
    },
    {
      title: '增减', dataIndex: 'delta', width: 80,
      render: (v: number) => <Text type={v < 0 ? 'danger' : 'success'} strong>{fmtDelta(v)}</Text>,
    },
    { title: '变动后余额', dataIndex: 'afterCount', width: 100 },
    { title: '操作人', dataIndex: 'operatorName', width: 90, render: (v?: string | null) => v || '系统' },
    { title: '备注', dataIndex: 'remark', ellipsis: true, render: (v: string) => v || '-' },
  ]

  return (
    <Table
      rowKey="id"
      size="small"
      loading={loading}
      columns={columns}
      dataSource={rows}
      pagination={{
        current: page,
        pageSize: 10,
        total,
        size: 'small',
        showSizeChanger: false,
        onChange: (p) => load(p),
      }}
      locale={{ emptyText: '暂无增减记录' }}
      scroll={{ x: 600 }}
    />
  )
}
