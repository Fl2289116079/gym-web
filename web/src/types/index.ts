/** 全局类型定义 —— 字段与 docs/PRD.md 附录 A（接口）附录 B（表结构）对齐 */

// ---------- 通用 ----------
export type Role = 'SUPER_ADMIN' | 'BRANCH_ADMIN' | 'COACH' | 'STUDENT'

export const ROLE_LABEL: Record<Role, string> = {
  SUPER_ADMIN: '超级管理员',
  BRANCH_ADMIN: '分馆长',
  COACH: '教练员',
  STUDENT: '学员',
}

/** 统一响应体（PRD 6.4） */
export interface ApiResp<T> {
  code: number
  msg: string
  data: T
}

/** 分页参数/响应（PRD 6.4） */
export interface PageParam {
  pageNum: number
  pageSize: number
}
export interface PageData<T> {
  total: number
  list: T[]
}

// ---------- 认证 ----------
export interface LoginUser {
  userId: number
  realName: string
  role: Role
  /** 登录账号：教练/分馆长/超管为手机号，学员为姓名（v1.2.0） */
  username?: string
  /** 绑定的教练档案 ID（v1.7.1 分馆长兼任教练；教练视角入口按「角色或 coachId」判定） */
  coachId?: number | null
}

export interface LoginResult extends LoginUser {
  /** Sa-Token 会话令牌，前端存 localStorage（PRD 6.4 第 6 条） */
  token: string
}

// ---------- 学员（PRD 4.3 字段表 / 附录 B student 表） ----------
export interface Student {
  id: number
  /** 所属分馆（v1.5.0）；超管看全部时列表据此显示分馆来源 */
  branchId?: number | null
  name: string
  parentPhone: string
  /** 学员卡号（v1.6.0 导入迁移，选填；non_null 序列化下可能拿到 undefined） */
  cardNo?: string | null
  /** 性别：男/女（v1.6.0，选填） */
  gender?: string | null
  /** 学员端登录账号（=姓名，重名时带序号）；未开通时为空（non_null 序列化下可能拿到 undefined） */
  accountName?: string | null
  /** v1.6.0 起可为空：导入的历史学员这三项留空，等续费或编辑档案时补 */
  project: string | null
  /** 剩余课时；不限次学员恒为 0，界面按 unlimited 显示「不限次」 */
  lessonCount: number
  /** 不限次卡（半年卡）：签到只记出勤、不扣课时，课时处只看到期时间 */
  unlimited: boolean
  /** 积分余额（PRD FR-15） */
  pointCount: number
  /** v1.6.0 起可为空：未设置到期时间（不参与到期预警） */
  expireDate: string | null // yyyy-MM-dd
  lessonType: string | null
  /** 实际是数字串！后端 VO 用 String 保留 "1680.00" 两位小数；进表单等按数字用的地方必须先 Number()（v2.2.1） */
  registrationPrice: number
  /** 主教练 ID（所属教练里最早指派的一位）。v1.4.0 起学员可归属多名教练，完整名单见 coachIds */
  coachId: number | null
  /** 所属教练姓名，多名用「、」拼接；没有教练时为空 */
  coachName: string | null
  /** 所属教练 ID 集合（v1.4.0，按指派先后）；空数组 = 未设置所属教练（non_null 序列化下可能拿到 undefined） */
  coachIds?: number[]
  /** 未设置所属教练：教练账号被删除后释放出来的学员，各端列表标蓝色 */
  noCoach?: boolean
  /** 学员账号状态：null=未开通，1=启用，0=停用 */
  accountStatus: number | null
  /** 课程时间（v1.5.0）：学员每周固定上的班级；空数组 = 还没选班 */
  classes?: StudentClass[]
  remark: string
  createdAt: string
  updatedAt: string
}

export interface StudentQuery {
  project?: string
  keyword?: string
  alertOnly?: boolean
  accountStatus?: number | null
  /** 按分馆筛选（v1.5.0，仅超管有效） */
  branchId?: number | null
  pageNum: number
  pageSize: number
}

/** 学员详情（后端 StudentDetailVO：档案 + 汇总 + 三类历史） */
export interface StudentDetail {
  student: Student
  renewals: Renewal[]
  renewalCount: number
  renewalTotalPrice: string
  renewalTotalLessons: number
  recentRecords: Consumption[]
  adjustLogs: AdjustLog[]
  todayConsumedCount: number
}

/** 新增/编辑学员入参。v1.2.0：所属教练必填；不限次卡不填课时数量；学员账号自动开通，不再手工录入。
 *  v1.4.0：所属教练可多名（coachIds，按选择顺序，第一位为主教练） */
export interface StudentSave {
  name: string
  parentPhone: string
  /** 学员卡号（v1.6.0，选填） */
  cardNo?: string | null
  /** 性别：男/女（v1.6.0，选填） */
  gender?: string | null
  project: string
  /** 普通课时卡必填（≥0）；不限次卡不传 */
  lessonCount?: number | null
  unlimited: boolean
  expireDate: string
  lessonType: string
  registrationPrice: number
  /** 所属教练（必填，可多名）；教练本人新增时不传，服务端固定为本人 */
  coachIds?: number[]
  /** 单值写法（旧页面兼容）；与 coachIds 同时传时以 coachIds 为准 */
  coachId?: number | null
  /** 课程时间（v1.5.0）：固定班级 ID 列表，覆盖式设置；空数组表示不选班 */
  classIds?: number[]
  remark?: string
}

// ---------- 续费（PRD 4.5 / renewal_record 表） ----------
export interface Renewal {
  id: number
  studentId: number
  price: number
  lessonCount: number
  /** 续费时选择的卡类型（v1.3.0）：true=不限次 false=限次，旧记录为空 */
  unlimited?: boolean | null
  expireDate: string | null
  remark: string
  operatorName: string
  renewTime: string
}

export interface RenewInput {
  price: number
  /** 续费目标卡类型（v1.3.0）：true=不限次 false=限次；可与学员原类型不同 */
  unlimited?: boolean
  /** 限次卡 ≥1；不限次卡续费只延长有效期，不传 */
  lessonCount?: number
  /** 限次卡留空表示只加课时；不限次卡必填 */
  expireDate?: string
  remark?: string
}

// ---------- 课时调整留痕（PRD 4.6 / lesson_adjust_log） ----------
export interface AdjustLog {
  id: number
  studentId: number
  delta: number
  beforeCount: number
  afterCount: number
  reason: string
  operatorName: string
  createdAt: string
}

// ---------- 消课记录（PRD 4.8 / consumption_record：一次签到一条） ----------
export interface Consumption {
  id: number
  studentId: number
  studentName: string
  coachId: number | null
  coachName: string | null
  /** 消课前/后课时；不限次学员为 0（界面不展示） */
  beforeCount: number
  afterCount: number
  /** 本次消课数：这次签到扣了几节课；不限次学员为 0 */
  lessonCount?: number
  /** 该学员是否不限次卡：记录里只显示签到时间，姓名后缀「（不限次）」 */
  unlimited?: boolean
  lessonType: string
  project: string
  operatorId: number | null
  operatorName: string | null
  /** AUTO：课程结束后系统自动签到（v1.5.0） */
  source: 'BATCH' | 'SCAN' | 'IMPORT' | 'AUTO'
  consumeTime: string
  /** 自动签到对应的课次 ID（v1.10.0 记录页补记请假用；手工消课为空） */
  sessionId?: number | null
}

export const SOURCE_LABEL: Record<Consumption['source'], string> = {
  BATCH: '批量消课',
  SCAN: '扫码签到',
  IMPORT: '历史导入',
  AUTO: '自动签到',
}

export interface ConsumptionQuery {
  studentId?: number
  /** 学员姓名模糊匹配（v1.2.0） */
  studentName?: string
  start?: string
  end?: string
  /** 任课教练：发起这次消课的教练 */
  coachId?: number
  /** 所属教练（v1.4.0 检索目录）：学员当前归属该教练，不区分由谁发起消课 */
  ownerCoachId?: number
  /** 仅预警学员（v1.4.0 检索目录）：学员当前触发三档预警任一档 */
  alertOnly?: boolean
  project?: string
  operatorId?: number
  source?: Consumption['source']
  /** 按分馆筛选（v1.5.0，仅超管有效） */
  branchId?: number | null
  pageNum: number
  pageSize: number
}

/** 批量消课的一条明细：学员 + 本次消课数（缺省 1） */
export interface ConsumeItem {
  studentId: number
  count: number
}

/** 消课签到处记当天请假的结果（v1.9.0）：学员今天可能有多节课，逐节返回处理情况 */
export interface StudentLeaveResult {
  /** 已记请假/已退回的课次说明 */
  handled: string[]
  /** 未能处理的课次及原因（已请过假、约到别的班等） */
  skipped: string[]
}

/** 批量消课结果（PRD 4.7.1：每人前→后） */
export interface ConsumeResult {
  studentId: number
  name: string
  /** 不限次卡：本次只签到、未扣课时（before/after 为 0） */
  unlimited: boolean
  /** 本次消课数（不限次学员为 0） */
  count: number
  before: number
  after: number
  /** 本次发放的每日上课积分（0 = 今日已发放，PRD 4.13） */
  pointDelta: number
}

/** 消课前预检项（确认弹窗数据，PRD 4.7.1 规则 4） */
export interface ConsumePrecheckItem {
  studentId: number
  name: string
  project: string
  lessonCount: number
  /** 不限次卡：弹窗里不出现「本次消课数」 */
  unlimited: boolean
  /** 该学员当日已消课次数 */
  todayCount: number
  /** 本次消课可获得的每日上课积分（0 = 今日已发放） */
  pointReward: number
  /** 是否满足消课条件（不限次，或课时 > 0） */
  sufficient: boolean
  /** 今天还没下的一节课（v1.5.0），如「周四 18:00–19:30 跆拳道」：下课后系统会自动签到；没有则为空 */
  scheduleToday?: string | null
}

// ---------- 积分（PRD 4.13 FR-15 / point_log 表） ----------
export type PointType = 'DAILY_REWARD' | 'MANUAL' | 'MANUAL_DEDUCT'

export const POINT_TYPE_LABEL: Record<PointType, string> = {
  DAILY_REWARD: '上课奖励',
  MANUAL: '手工增加',
  MANUAL_DEDUCT: '手工扣减',
}

/** 积分栏目（v1.2.0）：按姓名排序的学员及其积分余额 */
export interface PointStudent {
  studentId: number
  /** 所属分馆（v1.5.0）；超管看全部时列表据此显示分馆来源 */
  branchId?: number | null
  name: string
  project: string
  /** 所属教练姓名（v1.4.0 起可有多名，顿号拼接） */
  coachName: string | null
  pointCount: number
  /** 未设置所属教练：页面标蓝色 */
  noCoach?: boolean
}

export interface PointLog {
  id: number
  studentId: number
  /** 积分变动：正=增加，负=消耗 */
  delta: number
  beforeCount: number
  afterCount: number
  type: PointType
  remark: string
  operatorId: number | null
  /** 为空表示系统发放（non_null 序列化下可能拿到 undefined） */
  operatorName?: string | null
  recordId: number | null
  createdAt: string
}

/** 增加积分结果（与后端 PointResultVO 对齐） */
export interface PointAddResult {
  studentId: number
  name: string
  before: number
  after: number
  delta: number
}

/** 续费事务结果（与后端 RenewResultVO 对齐） */
export interface RenewResult {
  studentId: number
  name: string
  before: number
  after: number
  price: number
  lessonCount: number
  expireDate: string | null
  /** 不限次卡：续费只延长有效期，before/after 与 lessonCount 均为 0 */
  unlimited: boolean
}

// ---------- 教练（PRD 4.4 / coach 表） ----------
export interface Coach {
  id: number
  /** 所属分馆（v1.5.0） */
  branchId?: number | null
  name: string
  phone: string
  status: number // 1 在职 0 停用
  remark: string
  studentCount: number
  createdAt: string
}

export interface CoachSave {
  name: string
  phone: string
  initialPassword?: string
  /** 所属分馆（v1.5.0，仅超管可指定；不传取操作人的分馆） */
  branchId?: number | null
  remark?: string
  status?: number
}

/** 新建教练的响应：实际生效的初始密码（仅创建时返回一次，提示语以它为准） */
export interface CoachCreateResult {
  username: string
  realName: string
  role: string
  initialPassword: string
}

// ---------- 排课（v1.5.0，PRD 4.14 FR-16：每周固定时间上课的班级，下课后自动签到） ----------
/** 周几名称，下标 1=周一 … 7=周日 */
export const WEEKDAY_NAMES = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日']

/** 班级（schedule_class）：每周 weekday 那天 startTime–endTime 上课 */
export interface ScheduleClass {
  classId: number
  coachId: number
  coachName: string | null
  /** 课程类型（学习项目） */
  project: string
  /** 周几：1=周一 … 7=周日 */
  weekday: number
  startTime: string // HH:mm
  endTime: string // HH:mm
  /** 最高人数；空=不限人数 */
  capacity: number | null
  /** 1 启用 0 停用 */
  status: number
  /** 生效日期（含，yyyy-MM-dd）：从这天起每周上课 */
  validFrom?: string
  studentCount: number
  students: ScheduleStudent[]
}

/** 班级里的一名固定学员 */
export interface ScheduleStudent {
  studentId: number
  name: string
  project: string
  lessonCount: number | null
  unlimited: boolean | null
}

/** 新增 / 修改班级入参。修改时只传要改的字段；capacity 传 0 表示不限人数 */
export interface ScheduleSave {
  /** 上课教练（教练本人调用时不传，服务端固定为本人） */
  coachId?: number
  project?: string
  weekday?: number
  startTime?: string
  endTime?: string
  /** 最高人数；null=不限人数 */
  capacity?: number | null
  studentIds?: number[]
  /** 编辑用：1 启用 0 停用 */
  status?: number
}

/** 周课表的一个行标题：同一个开始时间一行 */
export interface TimetableSlot {
  startTime: string
  /** 行标题：这一行的课结束时间相同时为「HH:mm–HH:mm」，否则只有开始时间 */
  label: string
}

/** 周课表的一个格子（某个班） */
export interface TimetableCell {
  classId: number
  weekday: number
  startTime: string
  endTime: string
  project: string
  coachId: number
  coachName: string | null
  /** 最高人数；空=不限人数 */
  capacity: number | null
  studentCount: number
}

/** 周课表：行是上课时间，列是周一到周日 */
export interface Timetable {
  /** 这一周的周一 */
  weekStart: string
  /** 周一到周日的日期 */
  days: string[]
  slots: TimetableSlot[]
  cells: TimetableCell[]
}

/** 课程详情里的一名学员在这节课的情况 */
export interface ClassRosterStudent {
  studentId: number
  name: string
  lessonCount: number | null
  unlimited: boolean | null
  /** FIXED 固定班级 / BOOKING 约课 / WAITLIST 候补补进 */
  source: 'FIXED' | 'BOOKING' | 'WAITLIST'
  /** WAITING 待上课 / SIGNED 已签到 / LEAVE 请假 / SKIPPED 未签到 */
  status: 'WAITING' | 'SIGNED' | 'LEAVE' | 'SKIPPED'
  /** 未签到的原因 */
  message?: string | null
  bookingId?: number | null
  leaveId?: number | null
}

/** 课程详情（某班某天的一节课） */
export interface ClassRoster {
  classId: number
  project: string
  coachId: number
  coachName: string | null
  weekday: number
  /** yyyy-MM-dd */
  date: string
  startTime: string
  endTime: string
  /** 最高人数；空=不限人数 */
  capacity: number | null
  /** 这节课已下课后处理完（已自动签到） */
  processed: boolean
  students: ClassRosterStudent[]
}

/** 教练工作台的一节课提醒：课程类型、周几、时间、学员数 */
export interface ScheduleBrief {
  classId: number
  project: string
  /** yyyy-MM-dd */
  date: string
  /** 周几：1=周一 … 7=周日 */
  weekday: number
  startTime: string
  endTime: string
  studentCount: number
}

/** 学员所在的一个固定班级（学员列表、详情与编辑表单里的「课程时间」） */
export interface StudentClass {
  classId: number
  weekday: number
  startTime: string
  endTime: string
  project: string
  coachName: string | null
  /** 班级状态：1 启用 0 停用 */
  status: number
}

// ---------- 分馆（v1.5.0：数据按分馆隔离） ----------
export interface Branch {
  id: number
  name: string
  /** 1 启用 0 停用 */
  status: number
}

// ---------- 站内通知（v1.5.0） ----------
export type NotificationType =
  | 'LEAVE'
  | 'BOOKING'
  | 'BOOKING_CANCEL'
  | 'WAITLIST_OK'
  | 'AUTO_SIGNED'
  | 'AUTO_SIGN_FAILED'

export const NOTIFICATION_TYPE_LABEL: Record<NotificationType, string> = {
  LEAVE: '学员请假',
  BOOKING: '新约课',
  BOOKING_CANCEL: '取消约课',
  WAITLIST_OK: '候补成功',
  AUTO_SIGNED: '自动签到',
  AUTO_SIGN_FAILED: '未能签到',
}

export interface Notification {
  id: number
  type: NotificationType
  title: string
  content: string
  /** 点击跳转的页面路径；空串不跳 */
  link: string
  read: boolean
  createdAt: string
}

// ---------- 看板（PRD 4.2） ----------
export interface DashboardSummary {
  todayConsumption: number
  totalStudents: number
  alertStudents: number
  monthRenewalAmount: number
  /** 消课趋势：接口统一返回近 90 天的逐日消课人次，界面按 30 / 60 / 90 天截取（v1.4.0 管理侧也支持切换） */
  trend: { date: string; count: number }[]
  /** 近 90 天逐日续费金额（仅管理侧；界面按 30 / 60 / 90 天切换） */
  renewalTrend?: { date: string; amount: number }[]
  /** 教练的今日 / 明日课程提醒（仅教练） */
  todaySchedule?: ScheduleBrief[]
  tomorrowSchedule?: ScheduleBrief[]
  /** 当前生效的预警阈值（仅管理侧）：名单标题与标签文案据此显示 */
  lowLessonThreshold?: number
  nearExpireDays?: number
  /**
   * 预警名单（v1.4.0 起覆盖三档：已到期 / 临到期 / 课时少·无课时），与「预警学员数」同口径。
   * 此前只列临到期与已到期，学员管理里因课时少标了预警的学员在这里找不到。至多 20 条，按紧急程度排序。
   */
  alertList: {
    studentId: number
    name: string
    project: string
    lessonCount: number
    unlimited?: boolean
    expireDate: string
    daysLeft: number
    lowLesson?: boolean
    nearExpire?: boolean
    expired?: boolean
    /** 未设置所属教练：页面标蓝色 */
    noCoach?: boolean
    coachName?: string | null
  }[]
}

// ---------- 报表（PRD 4.9） ----------
export interface ConsumptionReportRow {
  dimension: string // 项目名或教练名
  count: number
  lessonTotal: number
}
export interface RenewalReportRow {
  month: string
  count: number
  amount: number
  lessonTotal: number
}
export interface ActiveStudentRow {
  studentId: number
  name: string
  project: string
  consumeCount: number
  lastConsumeTime: string | null
}

// ---------- 账号管理（PRD 4.12 / sys_user） ----------
export interface Account {
  userId: number
  /** 登录账号：教练/分馆长/超管为手机号，学员为姓名 */
  username: string
  realName: string
  role: Role
  status: number
  /** 学员账号关联的学员姓名 */
  studentName?: string | null
  lastLoginAt: string | null
  createdAt: string
}

/** 新建分馆长账号入参（仅超管）：登录名为手机号 */
export interface BranchAdminCreate {
  username: string
  realName: string
  password?: string
  /** 所辖分馆（v1.5.0，仅超管可建分馆长；不传取超管自己的分馆） */
  branchId?: number | null
}

// ---------- 字典/配置/日志（PRD 4.12 / dict_item、sys_config、operation_log） ----------
export interface DictItem {
  id: number
  dictType: 'PROJECT' | 'LESSON_TYPE'
  label: string
  sort: number
  status: number
}

export interface SysConfig {
  lowLessonThreshold: number
  nearExpireDays: number
  /** 每日上课积分（v1.4.0 起可自定义）：每名学员每个自然日首次签到消课获得的积分，0 表示不发 */
  dailyPointReward?: number
}

export interface OperationLog {
  id: number
  realName: string
  role: Role
  action: string
  target: string
  detail: string
  ip: string
  createdAt: string
}

// ---------- 学员端（PRD 4.11 / me 接口） ----------
export interface MeProfile {
  studentId: number
  name: string
  project: string
  lessonCount: number
  /** 不限次卡（半年卡）：课时处显示「半年卡不限次」，不显示数字 */
  unlimited: boolean
  expireDate: string
  lowLesson: boolean
  nearExpire: boolean
  expired: boolean
  /** 积分余额（PRD FR-15） */
  pointCount: number
}

/** 学员端「课程内容」的一节课（v1.5.0）：周几、时间、课程类型、教练、奖励积分，及请假 / 取消约课入口 */
export interface MeCourse {
  classId: number
  /** yyyy-MM-dd */
  date: string
  /** 周几：1=周一 … 7=周日 */
  weekday: number
  startTime: string
  endTime: string
  project: string
  coachName?: string | null
  /** 本次课程奖励的积分（取当前配置；0 表示当前不发） */
  reward: number
  /** 今天的上课积分已领取 */
  rewardedToday: boolean
  /** FIXED 固定班级 / BOOKING 约课 / WAITLIST 候补中 */
  type: 'FIXED' | 'BOOKING' | 'WAITLIST'
  /** PENDING 待上课 / SIGNED 已签到 / LEAVE 已请假 / SKIPPED 未签到；候补中固定为 WAITING */
  status: 'WAITING' | 'SIGNED' | 'LEAVE' | 'SKIPPED'
  bookingId?: number | null
  leaveId?: number | null
  /** 现在能否请假（上课 1 小时前） */
  canLeave: boolean
  /** 现在能否取消约课（上课前） */
  canCancelBooking: boolean
}

/** 约课页里可选的一节课（v1.5.0）：某天某个班及名额情况 */
export interface BookingOption {
  classId: number
  /** yyyy-MM-dd */
  date: string
  weekday: number
  startTime: string
  endTime: string
  project: string
  coachName?: string | null
  /** 最高人数；空=不限人数 */
  capacity: number | null
  /** 剩余名额；不限人数或本人已在班内时为空 */
  seatsLeft?: number | null
  /** 是否已在本班（固定班级、已约或候补中） */
  mine: boolean
  bookingId?: number | null
  /** 已约 / 候补中：BOOKED / WAITING */
  bookingStatus?: string | null
  /** 现在可以直接约 */
  bookable: boolean
  /** 班级已满，现在可以候补 */
  waitlistable: boolean
  /** 不能约的原因 */
  note?: string | null
  /** 可被调换的原课程（这一周本人的固定课程，还没上） */
  fromOptions?: { classId: number; label: string }[]
}

/** 约课结果（v1.5.0）：BOOKED 已约上 / WAITING 候补中 */
export interface BookingResult {
  status: 'BOOKED' | 'WAITING'
  message: string
}

// ---------- 超管删除账号（v1.4.0） ----------
export interface AccountDeleteResult {
  userId: number
  username: string
  realName: string
  role: Role
  /** 教练账号：被释放归属的学员数 */
  releasedStudents?: number
  /** 教练账号：释放后没有任何教练的学员数（页面标蓝色「未设置所属教练」） */
  noCoachStudents?: number
  /** 教练账号：随删除取消的排课节数（v1.5.0 起是删除的班级数） */
  cancelledSchedules?: number
}

// ---------- 学员批量导入（v1.4.0） ----------
export interface StudentImportRowIssue {
  /** Excel 行号（表头是第 1 行） */
  row: number
  name?: string | null
  reason: string
}

/** 导入是整份文件原子的：errors 非空即表示一行都没导入 */
export interface StudentImportResult {
  total: number
  /** 新导入的学员数 */
  imported: number
  errors: StudentImportRowIssue[]
  /** 覆盖更新的学员数：系统里已有姓名 + 手机号码都相同的学员（只更新文件里填了的字段） */
  updated: number
  /** 覆盖更新的行明细 */
  updatedRows: StudentImportRowIssue[]
}

// ---------- 本月续费详情（v1.3.0，工作台第 4 张卡进入） ----------
export interface MonthRenewalRecord {
  id: number
  studentId: number
  studentName: string
  project: string
  coachName: string | null
  unlimited: boolean
  price: number
  lessonCount: number
  expireDate: string | null
  remark: string
  operatorName: string | null
  renewTime: string
}

export interface MonthRenewalOverview {
  month: string
  /** 锚点日期（yyyy-MM-dd）：工作台续费折线点击某天跳转时是那一天，默认今天 */
  date?: string
  /** 教练筛选（v1.4.0，可空）：只统计归属该教练的学员 */
  coachId?: number | null
  coachName?: string | null
  totalAmount: number
  renewalCount: number
  studentCount: number
  monthDailyTrend: { date: string; amount: number }[]
  renewalTrend: { date: string; amount: number }[]
  records: MonthRenewalRecord[]
}

// ---------- 积分自定义快捷设置（v1.3.0） ----------
export interface PointPreset {
  id: number
  name: string
  /** 正数=增加，负数=扣减 */
  delta: number
  sort: number
}

export interface PointPresetInput {
  name: string
  delta: number
  sort?: number
}

// ---------- 月度学员数据本地备份（v1.3.0） ----------
export interface MonthlyBackupLog {
  id: number
  backupMonth: string
  fileName: string
  folderName: string
  studentCount: number
  operatorName: string
  createdAt: string
}

export interface MonthlyBackupStatus {
  currentMonth: string
  backedUpThisMonth: boolean
  studentCount: number
  lastBackupAt?: string | null
  lastBackupBy?: string | null
  lastFileName?: string | null
  lastFolderName?: string | null
  recentLogs: MonthlyBackupLog[]
}

// ---------- 超管更新日志与版本回档（v1.3.0） ----------
export interface VersionLog {
  version: string
  releaseDate: string
  current: boolean
  summary: string
  added: string[]
  changed: string[]
  fixed: string[]
  removed: string[]
}

export interface SnapshotItem {
  id: number
  versionTag: string
  title: string
  triggerType: 'VERSION' | 'MANUAL' | 'PRE_ROLLBACK'
  summary: Record<string, number>
  operatorName: string
  createdAt: string
}

export interface SnapshotOverview {
  currentVersion: string
  maxSnapshots: number
  rollbackEnabled: boolean
  snapshots: SnapshotItem[]
}

export interface RollbackResult {
  snapshotId: number
  versionTag: string
  title: string
  studentCount: number
  consumptionCount: number
  renewalCount: number
}
