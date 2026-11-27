import type { ApiChartView } from '@renderer/generated/api-chart-view'
import type { ApiLayoutView } from '@renderer/generated/api-layout-view'
import type { ApiPanelView } from '@renderer/generated/api-panel-view'
import type { Client } from '../client/Client'

/** 사용자 설정. 세션 사용자의 것만 오가며 디바이스 간 동기화됨. */
export function settingsApi(client: Client) {
  return {
    chartView: () => client.request<ApiChartView>('GET', '/session/chart-view'),
    saveChartView: (view: ApiChartView) =>
      client.request<ApiChartView>('PUT', '/session/chart-view', view),
    panelView: () => client.request<ApiPanelView>('GET', '/session/panel-view'),
    savePanelView: (view: ApiPanelView) =>
      client.request<ApiPanelView>('PUT', '/session/panel-view', view),
    layoutView: () => client.request<ApiLayoutView>('GET', '/session/layout-view'),
    saveLayoutView: (view: ApiLayoutView) =>
      client.request<ApiLayoutView>('PUT', '/session/layout-view', view),
  }
}
