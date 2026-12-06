/** 全局类型定义 —— 字段与 docs/PRD.md 附录 A（接口）附录 B（表结构）对齐 */

// ---------- 通用 ----------
export type Role = 'SUPER_ADMIN' | 'BRANCH_ADMIN' | 'COACH' | 'STUDENT'

export const ROLE_LABEL: Record<Role, string> = {
  SUPER_ADMIN: '超级管理员',
  BRANCH_ADMIN: '分管长',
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
  /** 学员登录名（手机号） */
  username: string
}

export interface LoginResult extends LoginUser {
  /** Sa-Token 会话令牌，前端存 localStorage（PRD 6.4 第 6 条） */
  token: string
}

// ---------- 学员（PRD 4.3 字段表 / 附录 B student 表） ----------
export interface Student {
  id: number
  name: string
  parentPhone: string
  accountPhone: string | null // 学员端登录手机号（可空=未开通）
  project: string
  lessonCount: number
  /** 积分余额（PRD FR-15） */
  pointCount: number
  expireDate: string // yyyy-MM-dd
  lessonType: string
  registrationPrice: number
  coachId: number | null
  coachName: string | null
  /** 学员账号状态：null=未开通，1=启用，0=停用 */
  accountStatus: number | null
  remark: string
  createdAt: string
  updatedAt: string
}

export interface StudentQuery {
  project?: string
  keyword?: string
  alertOnly?: boolean
  accountStatus?: number | null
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

/** 新增/编辑学员入参 */
export interface StudentSave {
  name: string
  parentPhone: string
  accountPhone?: string | null
  project: string
  lessonCount: number
  expireDate: string
  lessonType: string
  registrationPrice: number
  coachId?: number | null
  remark?: string
}

// ---------- 续费（PRD 4.5 / renewal_record 表） ----------
export interface Renewal {
  id: number
  studentId: number
  price: number
  lessonCount: number
  expireDate: string | null
  remark: string
  operatorName: string
  renewTime: string
}

export interface RenewInput {
  price: number
  lessonCount: number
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

// ---------- 消课记录（PRD 4.8 / consumption_record） ----------
export interface Consumption {
  id: number
  studentId: number
  studentName: string
  coachId: number | null
  coachName: string | null
  beforeCount: number
  afterCount: number
  lessonType: string
  project: string
  operatorId: number | null
  operatorName: string | null
  source: 'BATCH' | 'SCAN' | 'IMPORT'
  consumeTime: string
}

export const SOURCE_LABEL: Record<Consumption['source'], string> = {
  BATCH: '批量消课',
  SCAN: '扫码签到',
  IMPORT: '历史导入',
}

export interface ConsumptionQuery {
  studentId?: number
  start?: string
  end?: string
  coachId?: number
  project?: string
  operatorId?: number
  source?: Consumption['source']
  pageNum: number
  pageSize: number
}

/** 批量消课结果（PRD 4.7.1：每人前→后） */
export interface ConsumeResult {
  studentId: number
  name: string
  before: number
  after: number
  /** 本次发放的每日上课积分（0 = 今日已发放，PRD 4.13） */
  pointDelta: number
}

// ---------- 积分（PRD 4.13 FR-15 / point_log 表） ----------
export type PointType = 'DAILY_REWARD' | 'MANUAL'

export const POINT_TYPE_LABEL: Record<PointType, string> = {
  DAILY_REWARD: '上课奖励',
  MANUAL: '手工增加',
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
}

/** 批量消课确认数据：含当日已消课次数提示（PRD 4.7.1 规则 4） */
export interface BatchConsumePrecheck {
  results: { id: number; name: string; lessonCount: number; todayCount: number }[]
}

// ---------- 教练（PRD 4.4 / coach 表） ----------
export interface Coach {
  id: number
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
  remark?: string
  status?: number
}

// ---------- 扫码签到（PRD 4.7.2 / lesson_session） ----------
export interface LessonSession {
  token: string
  sessionId: number
  coachId: number
  coachName: string
  project: string
  expireAt: string
  status: number
  checkedIn: {
    studentId: number
    studentName: string
    consumeTime: string
    afterCount: number
  }[]
}

// ---------- 看板（PRD 4.2） ----------
export interface DashboardSummary {
  todayConsumption: number
  totalStudents: number
  alertStudents: number
  monthRenewalAmount: number
  trend: { date: string; count: number }[] // 近 30 天
  expiringList: {
    studentId: number
    name: string
    project: string
    lessonCount: number
    expireDate: string
    daysLeft: number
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
  username: string
  realName: string
  role: Role
  status: number
  lastLoginAt: string | null
  createdAt: string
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
  expireDate: string
  lowLesson: boolean
  nearExpire: boolean
  expired: boolean
  /** 积分余额（PRD FR-15） */
  pointCount: number
}
