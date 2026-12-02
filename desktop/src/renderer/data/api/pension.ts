import type { ApiPensionQuarterly } from '@renderer/generated/api-pension-quarterly'
import type { Client } from '../client/Client'

/** 국민연금 해외주식 보유 현황(F13). 설치 공용 자료라 세션만 있으면 누구나 같은 값을 받음. */
export function pensionApi(client: Client) {
  return {
    quarterly: () => client.request<ApiPensionQuarterly>('GET', '/pension/quarterly'),
  }
}
