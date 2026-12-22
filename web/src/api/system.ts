/** 看板/报表/导出/排课/积分栏目/月度备份/版本回档/系统管理/学员端 API（PRD 附录 A） */
import dayjs from 'dayjs'
import { get, post, put, del, download, fetchBlob } from './request'
import type {
  ActiveStudentRow, BookingOption, BookingResult, Branch, ClassRoster, Consumption, ConsumptionQuery, ConsumptionReportRow,
  DashboardSummary, DictItem, MeCourse, MeProfile, MonthRenewalOverview, MonthlyBackupStatus, Notification, OperationLog,
  PageData, PointLog, PointPreset, PointPresetInput, PointStudent, Renewal, RenewalReportRow, RollbackResult,
  ScheduleClass, ScheduleSave, SnapshotItem, SnapshotOverview, SysConfig, Timetable, VersionLog,
} from '@/types'

export const dashboardApi = {
  summary: () => get<DashboardSummary>('/dashboard/summary'),
  /**
   * 续费详情（v1.3.0，工作台第 4 张卡点击进入）。
   * v1.4.0：date 指定看哪个月（工作台续费折线点击某天跳转过来，默认本月）；coachId 只看某位教练名下学员。
   */
  monthRenewals: (params?: { date?: string; coachId?: number }) =>
    get<MonthRenewalOverview>('/dashboard/month-renewals', params),
}

export const reportApi = {
  consumption: (start: string, end: string, groupBy: 'project' | 'coach') =>
    get<ConsumptionReportRow[]>('/reports/consumption', { start, end, groupBy }),
  renewal: (start: string, end: string) => get<RenewalReportRow[]>('/reports/renewal', { start, end }),
  active: (start: string, end: string) => get<ActiveStudentRow[]>('/reports/active', { start, end }),
  alertList: () => get<PageData<never>>('/students', { alertOnly: true, pageNum: 1, pageSize: 100 }),
}

/** 导出格式：取值即接口 format 参数与文件后缀，默认 Excel（PRD 4.10） */
export type ExportFormat = 'xlsx' | 'csv'

export const exportApi = {
  /** 学员名单 Excel/CSV（PRD 4.10：CSV 带 UTF-8 BOM，Excel 不乱码） */
  students: (format: ExportFormat) =>
    download('/export/students', { format }, `学员名单_${today()}.${format}`),

  /** 消课记录 Excel/CSV（跟随当前筛选） */
  records: (format: ExportFormat, start?: string, end?: string) =>
    download('/export/records', { format, start, end }, `消课记录_${start ?? ''}_${end ?? ''}.${format}`),

  /**
   * 消课记录明细导出（v1.4.0，xlsx；消课记录页「导出」与学员详情共用）。
   * 跟随筛选条件：批量检索结果，或单个学员（studentId）的全部记录。
   */
  consumptions: (q: Partial<ConsumptionQuery>, fallbackName: string) =>
    download('/export/consumptions', { ...q }, fallbackName),

  /** 综合报表 Excel 双 Sheet（PRD 4.10：默认最近 1 年） */
  report: () => download('/export/report', undefined, `综合报表_${today()}.xlsx`),
}

/**
 * 排课（v1.5.0，PRD 4.14 FR-16）：每周固定时间上课的班级。
 * 教练只看 / 只排自己的班；分馆长看本馆全部教练，不传 coachId 即课程总表。
 */
export const scheduleApi = {
  /** 班级下拉（新增 / 编辑学员的「课程时间」等）：默认只取启用中的；includeDisabled 连已停用的一起返回。branchId 仅超管有效 */
  options: (branchId?: number | null, includeDisabled = false) =>
    get<ScheduleClass[]>('/schedule/options', { branchId: branchId ?? undefined, includeDisabled: includeDisabled || undefined }),
  /** 周课表：date 是这一周里的任意一天（默认今天） */
  timetable: (params?: { coachId?: number | null; date?: string }) => get<Timetable>('/schedule/timetable', params),
  get: (id: number) => get<ScheduleClass>(`/schedule/${id}`),
  /** 课程详情：某班某天的一节课与逐人签到情况 */
  roster: (id: number, date?: string) => get<ClassRoster>(`/schedule/${id}/roster`, { date }),
  create: (data: ScheduleSave) => post<ScheduleClass>('/schedule', data),
  /** 修改班级：只传要改的字段 */
  update: (id: number, data: ScheduleSave) => put<ScheduleClass>(`/schedule/${id}`, data),
  remove: (id: number) => del<null>(`/schedule/${id}`),
  addStudents: (id: number, studentIds: number[]) => post<ScheduleClass>(`/schedule/${id}/students`, { studentIds }),
  removeStudent: (id: number, studentId: number) => del<null>(`/schedule/${id}/students/${studentId}`),
  /** 教练补记请假（v1.7.0）：时间不限，已自动签到的那节退回课时与当日上课积分 */
  leaveStudent: (id: number, studentId: number, data: { date: string; reason?: string }) =>
    post<null>(`/schedule/${id}/students/${studentId}/leave`, data),
}

/** 分馆（v1.5.0）：任何登录用户可读启用中的分馆；增改仅超管 */
export const branchApi = {
  list: () => get<Branch[]>('/branches'),
  create: (name: string) => post<Branch>('/branches', { name }),
  update: (id: number, data: { name?: string; status?: number }) => put<Branch>(`/branches/${id}`, data),
}

/** 站内通知（v1.5.0）：只看得到发给自己的 */
export const notificationApi = {
  page: (pageNum = 1, pageSize = 20) => get<PageData<Notification>>('/notifications', { pageNum, pageSize }),
  /** 未读数；后端 Long 序列化成字符串，这里统一成数字 */
  unreadCount: async () => Number(await get<number | string>('/notifications/unread-count')),
  markAllRead: () => put<null>('/notifications/read'),
}

/** 积分栏目（v1.2.0）与积分快捷设置（v1.3.0） */
export const pointsApi = {
  students: (keyword: string | undefined, pageNum = 1, pageSize = 20, branchId?: number | null) =>
    get<PageData<PointStudent>>('/points/students', { keyword, pageNum, pageSize, branchId: branchId ?? undefined }),
  presets: () => get<PointPreset[]>('/points/presets'),
  createPreset: (data: PointPresetInput) => post<PointPreset>('/points/presets', data),
  updatePreset: (id: number, data: PointPresetInput) => put<PointPreset>(`/points/presets/${id}`, data),
  deletePreset: (id: number) => del<null>(`/points/presets/${id}`),
}

/** 月度学员数据本地备份（v1.3.0，仅分馆长/超管） */
export const backupApi = {
  monthlyStatus: () => get<MonthlyBackupStatus>('/backup/monthly/status'),
  monthlyFile: () => fetchBlob('/backup/monthly/file', undefined, `学员数据备份_${today().slice(0, 7)}_${today()}.xlsx`),
  confirmMonthly: (fileName: string, folderName?: string) =>
    post<MonthlyBackupStatus>('/backup/monthly/confirm', { fileName, folderName: folderName ?? '' }),
}

/** 超管更新日志与版本数据存档/回档（v1.3.0，仅 SUPER_ADMIN） */
export const versionApi = {
  changelog: () => get<VersionLog[]>('/system/changelog'),
  snapshots: () => get<SnapshotOverview>('/system/snapshots'),
  createSnapshot: (title?: string) => post<SnapshotItem>('/system/snapshots', { title }),
  rollback: (id: number, password: string) => post<RollbackResult>(`/system/snapshots/${id}/rollback`, { password }),
}

export const systemApi = {
  /** 字典项；includeDisabled=true 时连已停用项一起返回（字典管理页用，各处下拉只取启用项） */
  dictList: (dictType: 'PROJECT' | 'LESSON_TYPE', includeDisabled = false) =>
    get<DictItem[]>('/dict', { dictType, includeDisabled }),

  dictCreate: (dictType: 'PROJECT' | 'LESSON_TYPE', label: string) =>
    post<DictItem>('/dict', { dictType, label }),

  dictUpdate: (id: number, label: string, sort: number, status: number) =>
    put<DictItem>(`/dict/${id}`, { label, sort, status }),

  /** 预警阈值：任何已登录角色可读（阈值改动要同步到每个子账号的预警计算） */
  configGet: () => get<SysConfig>('/configs'),

  configUpdate: (data: SysConfig) => put<null>('/configs', data),

  logs: (start?: string, end?: string, pageNum = 1, pageSize = 20) =>
    get<PageData<OperationLog>>('/logs', { start, end, pageNum, pageSize }),
}

/** 学员端 me 接口（PRD 4.11） */
export const meApi = {
  profile: () => get<MeProfile>('/me/profile'),
  consumptions: (pageNum = 1, pageSize = 20) =>
    get<PageData<Consumption>>('/me/consumptions', { pageNum, pageSize }),
  renewals: () => get<Renewal[]>('/me/renewals'),
  /** 本人积分流水（PRD FR-15） */
  pointLogs: (pageNum = 1, pageSize = 20) =>
    get<PageData<PointLog>>('/me/point-logs', { pageNum, pageSize }),
  /** 课程内容（v1.5.0）：本人今天起 7 天内的课（周几、时间、课程类型、教练、奖励积分）及请假 / 取消约课入口 */
  schedule: () => get<MeCourse[]>('/me/schedule'),
  /** 约课可选的班级（v1.5.0）：今天起 7 天内本馆的每一节课及名额 */
  bookingOptions: () => get<BookingOption[]>('/me/booking-options'),
  /** 约课；班级已满时传 waitlistOk=true 进入候补 */
  book: (data: { classId: number; date: string; fromClassId?: number | null; waitlistOk?: boolean; remark?: string }) =>
    post<BookingResult>('/me/bookings', data),
  cancelBooking: (id: number) => del<null>(`/me/bookings/${id}`),
  /** 请假：这节课不自动签到（须在上课 1 小时前） */
  leave: (data: { classId: number; date: string; reason?: string }) => post<null>('/me/leaves', data),
}

/** 导出文件名里的日期按本地时区取（原实现用 toISOString 取的是 UTC 日期，北京时间 0–8 点会差一天） */
function today(): string {
  return dayjs().format('YYYY-MM-DD')
}
