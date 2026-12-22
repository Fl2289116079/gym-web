/** 学员卡片列表（PRD V2.9 附录 C）：触屏设备替代 11 列表格——姓名 + 关键数字 + 预警标签 + 行内操作，
 *  整卡可点开详情，不再横向滚动。信息与操作和表格完全同源（同一份 rows / 同一套预警口径） */
import { Button, Card, Popconfirm, Space, Tag, Typography } from 'antd'
import { RightOutlined } from '@ant-design/icons'
import type { TablePaginationConfig } from 'antd/es/table'
import { Pagination } from 'antd'
import { getAlerts, alertRowStyle, useThreshold, type Threshold } from '@/utils/alert'
import { NO_COACH_COLOR, NO_COACH_LABEL, hasNoCoach } from '@/utils/constants'
import { fmtDate } from '@/utils/format'
import { useThemeStore } from '@/stores/theme'
import type { Student } from '@/types'

const { Text } = Typography

/** 卡片上的预警标签：与学员管理表格「预警」列同口径 */
function alertTagList(r: Student, threshold: Threshold) {
  const flags = getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited)
  const tags: React.ReactNode[] = []
  if (!r.unlimited) {
    if (r.lessonCount <= 0) tags.push(<Tag key="none">无课时</Tag>)
    else if (flags.lowLesson) tags.push(<Tag key="low" color="orange">课时少</Tag>)
  }
  if (flags.nearExpire) tags.push(<Tag key="near" color="volcano">临到期</Tag>)
  if (flags.expired) tags.push(<Tag key="exp" color="red">已到期</Tag>)
  return tags
}

type Props = {
  rows: Student[]
  loading: boolean
  /** 分馆长/超管：开放编辑、续费、调整、删除、开通账号（教练只有详情，PRD 3.2） */
  manager: boolean
  pagination: TablePaginationConfig
  onDetail: (r: Student) => void
  onEdit: (r: Student) => void
  onRenew: (r: Student) => void
  onAdjust: (r: Student) => void
  onArchive: (r: Student) => Promise<void>
  onOpenAccount: (r: Student) => void
}

export default function StudentCardList(props: Props) {
  const { rows, loading, manager, pagination } = props
  const threshold = useThreshold()
  const dark = useThemeStore((s) => s.mode) === 'dark'

  return (
    <div>
      <Space direction="vertical" size={10} style={{ width: '100%' }}>
        {rows.map((r) => {
          const flags = getAlerts(r.lessonCount, r.expireDate, threshold, r.unlimited)
          return (
            /* 预警着色（PRD 4.3）与表格行同一套颜色；深色模式下半透明底 */
            <Card
              key={r.id}
              size="small"
              className="card-lift"
              loading={loading}
              onClick={() => props.onDetail(r)}
              style={{ cursor: 'pointer', ...alertRowStyle(flags, r.lessonCount, r.unlimited, dark) }}
              styles={{ body: { padding: 12 } }}
            >
              {/* 第一行：姓名 + 卡类型 + 预警标签；整卡可点，右侧箭头提示 */}
              <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
                <Text strong style={{ fontSize: 15, color: hasNoCoach(r) ? NO_COACH_COLOR : undefined }}>
                  {r.name}
                </Text>
                {r.unlimited && <Tag color="purple" style={{ marginRight: 0 }}>不限次</Tag>}
                <span style={{ flex: 1 }} />
                {alertTagList(r, threshold)}
                <RightOutlined style={{ fontSize: 12, color: dark ? '#8A8FA3' : '#B8BCC9' }} />
              </div>

              {/* 关键信息两列网格 */}
              <div
                style={{
                  display: 'grid',
                  gridTemplateColumns: '1fr 1fr',
                  rowGap: 3,
                  columnGap: 12,
                  fontSize: 13,
                  marginTop: 8,
                }}
              >
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>剩余课时 </Text>
                  {r.unlimited ? <Tag color="purple" style={{ marginRight: 0 }}>不限次</Tag>
                    : <Text strong={!r.unlimited} style={r.lessonCount <= 0 ? { color: '#86868B' } : undefined}>{r.lessonCount}</Text>}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>到期 </Text>
                  <Text type={flags.expired ? 'danger' : undefined}>{fmtDate(r.expireDate)}</Text>
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>项目 </Text>
                  {r.project || '-'}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>积分 </Text>
                  {r.pointCount ?? 0}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>教练 </Text>
                  {hasNoCoach(r)
                    ? <Text style={{ color: NO_COACH_COLOR }}>{NO_COACH_LABEL}</Text>
                    : r.coachName ?? '-'}
                </div>
                <div>
                  <Text type="secondary" style={{ fontSize: 12 }}>电话 </Text>
                  {r.parentPhone}
                </div>
                {manager && (
                  <div style={{ gridColumn: '1 / -1' }}>
                    <Text type="secondary" style={{ fontSize: 12 }}>账号 </Text>
                    {r.accountStatus == null ? (
                      <>
                        <Tag style={{ marginRight: 0 }}>未开通</Tag>
                        <Button type="link" size="small" style={{ padding: '0 4px' }} onClick={(e) => { e.stopPropagation(); props.onOpenAccount(r) }}>
                          开通
                        </Button>
                      </>
                    ) : (
                      <>
                        <Text style={{ fontSize: 12 }}>{r.accountName ?? ''}</Text>
                        {r.accountStatus === 1 ? <Tag color="green" style={{ marginRight: 0 }}>启用</Tag> : <Tag color="red" style={{ marginRight: 0 }}>停用</Tag>}
                      </>
                    )}
                  </div>
                )}
              </div>

              {/* 操作行：按钮比表格里的链接大，好按；阻止冒泡避免整卡误开详情 */}
              <div style={{ marginTop: 10, paddingTop: 8, borderTop: `1px dashed ${dark ? '#262A38' : '#EEF0F6'}` }}>
                <Space size={4} wrap>
                  <Button size="small" onClick={(e) => { e.stopPropagation(); props.onDetail(r) }}>详情</Button>
                  {manager && (
                    <>
                      <Button size="small" onClick={(e) => { e.stopPropagation(); props.onEdit(r) }}>编辑</Button>
                      <Button size="small" type="primary" ghost onClick={(e) => { e.stopPropagation(); props.onRenew(r) }}>续费</Button>
                      {!r.unlimited && (
                        <Button size="small" onClick={(e) => { e.stopPropagation(); props.onAdjust(r) }}>调整</Button>
                      )}
                      {/* 归档确认拦在包裹层不冒泡（v1.7.1 同款修复，整卡 onClick 下必须拦） */}
                      <span onClick={(e) => e.stopPropagation()}>
                        <Popconfirm
                          title="确认归档该学员？"
                          description={`姓名：${r.name}｜剩余课时：${r.unlimited ? '不限次' : r.lessonCount}。归档后默认列表不再显示，历史记录完整保留。`}
                          okText="确认归档"
                          okButtonProps={{ danger: true }}
                          onConfirm={() => props.onArchive(r)}
                        >
                          <Button size="small" danger>删除</Button>
                        </Popconfirm>
                      </span>
                    </>
                  )}
                </Space>
              </div>
            </Card>
          )
        })}
      </Space>
      {/* 分页：触屏用简单模式（页码 + 前后翻页），不再占两行；接口 total 为字符串，数值化比较 */}
      {Number(pagination.total) > 0 ? (
        <div style={{ display: 'flex', justifyContent: 'center', padding: '14px 0 2px' }}>
          <Pagination size="small" simple current={pagination.current} pageSize={pagination.pageSize} total={Number(pagination.total)} onChange={pagination.onChange} />
        </div>
      ) : null}
    </div>
  )
}
