/** 积分栏目（PRD FR-15，v1.2.0 新增独立菜单）：学员按姓名排序、可按姓名检索，点击学员查看积分余额与增减记录。
 *  超管 / 分馆长看全馆并可增减，教练只看所带学员；增减走 PointChangeModal */
import { useCallback, useEffect, useState } from 'react'
import { Button, Card, Col, Empty, Input, Row, Table, Tag, Typography } from 'antd'
import type { ColumnsType } from 'antd/es/table'
import { SwapOutlined } from '@ant-design/icons'
import { pointsApi } from '@/api/system'
import { studentApi } from '@/api/students'
import { fmtDateTime, fmtDelta } from '@/utils/format'
import { POINT_TYPE_LABEL } from '@/types'
import type { PointLog, PointStudent, PointType } from '@/types'
import PointChangeModal from './PointChangeModal'

const { Text } = Typography
const PAGE_SIZE = 20

export default function Points() {
  const [rows, setRows] = useState<PointStudent[]>([])
  const [total, setTotal] = useState(0)
  const [pageNum, setPageNum] = useState(1)
  const [keyword, setKeyword] = useState('')
  const [loading, setLoading] = useState(false)
  const [current, setCurrent] = useState<PointStudent | null>(null)
  /** 积分余额单独持有：调整后用返回值更新，不回读列表快照 */
  const [balance, setBalance] = useState(0)
  const [changeOpen, setChangeOpen] = useState(false)
  const [logVersion, setLogVersion] = useState(0)

  const load = useCallback(async () => {
    setLoading(true)
    try {
      const data = await pointsApi.students(keyword || undefined, pageNum, PAGE_SIZE)
      setRows(data.list)
      setTotal(data.total)
    } catch {
      /* 拦截器已提示 */
    } finally {
      setLoading(false)
    }
  }, [keyword, pageNum])

  useEffect(() => {
    load()
  }, [load])

  const pick = (row: PointStudent) => {
    setCurrent(row)
    setBalance(row.pointCount)
  }

  /** 增减后刷新：左侧余额、右侧余额与记录一起更新 */
  const afterChange = async (after: number) => {
    setBalance(after)
    setLogVersion((v) => v + 1)
    await load()
    // 当前学员可能已翻到别页：仍以其最新余额为准
    if (current) setCurrent({ ...current, pointCount: after })
  }

  const columns: ColumnsType<PointStudent> = [
    {
      title: '姓名', dataIndex: 'name', width: 110,
      render: (v: string, r) => (
        <Text strong={current?.studentId === r.studentId} style={current?.studentId === r.studentId ? { color: '#0066D6' } : undefined}>{v}</Text>
      ),
    },
    { title: '项目', dataIndex: 'project', width: 90 },
    { title: '所属教练', dataIndex: 'coachName', width: 90, render: (v: string | null) => v ?? '未分配' },
    {
      title: '积分', dataIndex: 'pointCount', width: 80,
      render: (v: number) => <Text strong style={{ color: '#D48806' }}>{v}</Text>,
    },
  ]

  return (
    <Row gutter={16}>
      <Col xs={24} lg={9}>
        <Card
          title="学员积分"
          styles={{ body: { paddingTop: 12 } }}
          extra={<Text type="secondary">共 {total} 名学员</Text>}
        >
          <Input.Search
            placeholder="按学员姓名检索"
            allowClear
            style={{ marginBottom: 12 }}
            onSearch={(v) => { setKeyword(v.trim()); setPageNum(1) }}
          />
          <Table
            rowKey="studentId"
            size="small"
            loading={loading}
            columns={columns}
            dataSource={rows}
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
            current && (
              <Button type="primary" size="small" icon={<SwapOutlined />} onClick={() => setChangeOpen(true)}>
                增加 / 扣减
              </Button>
            )
          }
        >
          {!current ? (
            <Empty description="点击左侧学员，查看积分数量与增减记录" style={{ padding: '48px 0' }} />
          ) : (
            <>
              <div style={{ display: 'flex', alignItems: 'baseline', gap: 8, marginBottom: 12 }}>
                <span style={{ fontSize: 32, fontWeight: 700, color: '#D48806', lineHeight: 1 }}>{balance}</span>
                <Text type="secondary">积分</Text>
                <Tag style={{ marginLeft: 8 }}>{current.project}</Tag>
              </div>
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
          onCancel={() => setChangeOpen(false)}
          onSaved={(r) => { setChangeOpen(false); afterChange(r.after) }}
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
