/** 消课记录卡片列表（PRD V2.9 附录 C）：触屏设备替代 12 列表格——一条记录一张卡，
 *  不再横向滚动约 1300px。字段与表格完全同源，自动签到记录保留「补记请假」、手动消课记录保留「撤回」（v2.2.0） */
import { Button, Card, Popconfirm, Space, Tag, Typography } from 'antd'
import type { TablePaginationConfig } from 'antd/es/table'
import { Pagination } from 'antd'
import { fmtDateTime } from '@/utils/format'
import { SOURCE_LABEL, type Consumption } from '@/types'
import { useThemeStore } from '@/stores/theme'

const { Text } = Typography

/** 记录里的学员名：不限次学员加后缀，便于一眼区分（PRD 4.7.1，与列表页同口径） */
const recordStudentName = (r: Consumption): string =>
  r.unlimited ? `${r.studentName}（不限次）` : r.studentName

type Props = {
  rows: Consumption[]
  loading: boolean
  pagination: TablePaginationConfig
  /** 正在补记请假的那条记录 ID（按钮 loading 用） */
  leavingId: number | null
  onLeave: (r: Consumption) => void
  /** 正在撤回的那条记录 ID（按钮 loading 用，v2.2.0） */
  revokingId: number | null
  onRevoke: (r: Consumption) => void
}

const SOURCE_COLOR: Record<string, string> = {
  MANUAL: 'blue',
  AUTO: 'green',
  ADJUST: 'orange',
}

export default function RecordCardList({ rows, loading, pagination, leavingId, onLeave, revokingId, onRevoke }: Props) {
  const dark = useThemeStore((s) => s.mode) === 'dark'

  return (
    <div>
      <Space direction="vertical" size={10} style={{ width: '100%' }}>
        {rows.map((r) => (
          <Card key={r.id} size="small" loading={loading} styles={{ body: { padding: 12 } }}>
            {/* 第一行：学员 + 消课数 + 来源 */}
            <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
              <Text strong style={{ fontSize: 15 }}>{recordStudentName(r)}</Text>
              <span style={{ flex: 1 }} />
              {r.unlimited
                ? <Tag color="purple" style={{ marginRight: 0 }}>签到出勤</Tag>
                : <Tag color="volcano" style={{ marginRight: 0 }}>{`消课 ${r.lessonCount ?? 1} 课时`}</Tag>}
              <Tag color={SOURCE_COLOR[r.source] ?? 'default'} style={{ marginRight: 0 }}>{SOURCE_LABEL[r.source]}</Tag>
            </div>

            <div style={{ fontSize: 13, marginTop: 8 }}>
              <div>
                <Text type="secondary" style={{ fontSize: 12 }}>时间 </Text>
                {fmtDateTime(r.consumeTime)}
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', rowGap: 2, marginTop: 2 }}>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>项目 </Text>
                  {r.project || '-'}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>课时类型 </Text>
                  {r.lessonType || '-'}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>任课教练 </Text>
                  {r.coachName ?? '-'}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>操作人 </Text>
                  {r.operatorName ?? '-'}
                </div>
                {/* 不限次学员没有课时余额变化，不显示（PRD 4.7.1） */}
                {!r.unlimited && (
                  <div>
                    <Text type="secondary" style={{ fontSize: 12 }}>课时 </Text>
                    {r.beforeCount} → {r.afterCount}
                  </div>
                )}
              </div>
            </div>

            {/* v1.10.0：自动签到记录补记请假；v2.2.0：手动消课记录可直接撤回（退课时退积分、删记录） */}
            {(r.source === 'AUTO' || r.source === 'BATCH') && (
              <div style={{ marginTop: 10, paddingTop: 8, borderTop: `1px dashed ${dark ? '#262A38' : '#EEF0F6'}` }}>
                {r.source === 'AUTO' ? (
                  <Popconfirm
                    title={`给「${recordStudentName(r)}」补记这节课的请假？`}
                    description="将退回本次扣的课时与积分，并删除这条消课记录"
                    okText="补记请假"
                    cancelText="取消"
                    onConfirm={() => onLeave(r)}
                  >
                    <Button size="small" danger loading={leavingId === r.id}>请假</Button>
                  </Popconfirm>
                ) : (
                  <Popconfirm
                    title={`撤回「${recordStudentName(r)}」这条消课记录？`}
                    description="将退回本次扣的课时与积分，并删除这条消课记录"
                    okText="撤回"
                    cancelText="取消"
                    onConfirm={() => onRevoke(r)}
                  >
                    <Button size="small" danger loading={revokingId === r.id}>撤回</Button>
                  </Popconfirm>
                )}
              </div>
            )}
          </Card>
        ))}
      </Space>
      {/* 空态：接口分页 total 实测为字符串（"0"），须数值化比较 */}
      {rows.length === 0 && !loading ? (
        <Typography.Text type="secondary">这一天暂无消课记录，可翻看其它日期或在「检索目录」里按条件查询</Typography.Text>
      ) : null}
      {Number(pagination.total) > 0 ? (
        <div style={{ display: 'flex', justifyContent: 'center', padding: '14px 0 2px' }}>
          <Pagination size="small" simple current={pagination.current} pageSize={pagination.pageSize} total={Number(pagination.total)} onChange={pagination.onChange} />
        </div>
      ) : null}
    </div>
  )
}
