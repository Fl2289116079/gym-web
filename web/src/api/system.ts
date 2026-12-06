/** 看板/报表/导出/扫码签到/系统管理/学员端 API（PRD 附录 A） */
import { get, post, put, download } from './request'
import type {
  ActiveStudentRow, ConsumptionReportRow, DashboardSummary, DictItem,
  LessonSession, MeProfile, OperationLog, PageData, Consumption,
  PointLog, Renewal, RenewalReportRow, SysConfig,
} from '@/types'

export const dashboardApi = {
  summary: () => get<DashboardSummary>('/dashboard/summary'),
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

  /** 综合报表 Excel 双 Sheet（PRD 4.10：默认最近 1 年） */
  report: () => download('/export/report', undefined, `综合报表_${today()}.xlsx`),
}

export const sessionApi = {
  /** 发起课堂签到会话（二维码链接，PRD 4.7.2） */
  create: (project: string) => post<LessonSession>('/sessions', { project }),

  /** 会话详情 + 已签到名单（教练端轮询） */
  detail: (token: string) => get<LessonSession>(`/sessions/${token}`),

  /** 学员扫码签到（幂等，PRD 6.5.2） */
  checkin: (token: string) => post<{ studentName: string; afterCount: number }>(`/sessions/${token}/checkin`),
}

export const systemApi = {
  dictList: (dictType: 'PROJECT' | 'LESSON_TYPE') => get<DictItem[]>('/dict', { dictType }),

  dictCreate: (dictType: 'PROJECT' | 'LESSON_TYPE', label: string) =>
    post<DictItem>('/dict', { dictType, label }),

  dictUpdate: (id: number, label: string, sort: number, status: number) =>
    put<DictItem>(`/dict/${id}`, { label, sort, status }),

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
}

function today(): string {
  return new Date().toISOString().slice(0, 10)
}
