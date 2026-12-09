/** 看板/报表/导出/排课/积分栏目/月度备份/版本回档/系统管理/学员端 API（PRD 附录 A） */
import dayjs from 'dayjs'
import { get, post, put, del, download, fetchBlob } from './request'
import type {
  ActiveStudentRow, Consumption, ConsumptionQuery, ConsumptionReportRow, DashboardSummary, DictItem,
  MeCourse, MeProfile, MonthRenewalOverview, MonthlyBackupStatus, OperationLog, PageData, PointLog,
  PointPreset, PointPresetInput, PointStudent, Renewal, RenewalReportRow, RollbackResult,
  ScheduleClass, ScheduleSave, SnapshotItem, SnapshotOverview, SysConfig, VersionLog,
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

/** 排课（PRD 4.14 FR-16）：教练只看/只排自己的课，分馆长/超管可给任意教练排课 */
export const scheduleApi = {
  list: (date: string, coachId?: number) => get<ScheduleClass[]>('/schedule', { date, coachId }),
  /** 新增排课，返回生成的节数（选了每周重复时会多于 1） */
  create: (data: ScheduleSave) => post<number>('/schedule', data),
  remove: (id: number) => del<null>(`/schedule/${id}`),
}

/** 积分栏目（v1.2.0）与积分快捷设置（v1.3.0） */
export const pointsApi = {
  students: (keyword: string | undefined, pageNum = 1, pageSize = 20) =>
    get<PageData<PointStudent>>('/points/students', { keyword, pageNum, pageSize }),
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
  /** 课程内容（v1.4.0）：本人今天起 7 天内的排课（上课时间、课程类型、所属教练、本次课程奖励积分） */
  schedule: () => get<MeCourse[]>('/me/schedule'),
}

/** 导出文件名里的日期按本地时区取（原实现用 toISOString 取的是 UTC 日期，北京时间 0–8 点会差一天） */
function today(): string {
  return dayjs().format('YYYY-MM-DD')
}
