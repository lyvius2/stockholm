import type { ApiCredentialCheck } from '@renderer/generated/api-credential-check'
import type { ApiCredentialKind } from '@renderer/generated/api-credential-kind'
import type { ApiSetupStateSchema as ApiCredentialSummary } from '@renderer/generated/api-setup-state'
import type { ApiUser } from '@renderer/generated/api-user'
import type { Client } from '../client/Client'

export type { ApiCredentialSummary }

/** 회원 관리·공유 키(admin + step-up). 키 값은 응답에 없음. */
export function adminApi(client: Client) {
  const member = (userId: string) => `/admin/members/${encodeURIComponent(userId)}`
  const credential = (kind: string) => `/admin/credentials/${encodeURIComponent(kind)}`
  return {
    members: () => client.request<ApiUser[]>('GET', '/admin/members'),
    /** 코드는 이 응답에만 있고 24시간 동안 1회만 유효함. */
    issueRegistrationCode: () =>
      client.request<{ code: string }>('POST', '/admin/members/registration-codes', {}),
    suspend: (userId: string) => client.request<null>('POST', `${member(userId)}/suspend`, {}),
    resume: (userId: string) => client.request<null>('POST', `${member(userId)}/resume`, {}),
    deleteToss: (userId: string) =>
      client.request<null>('DELETE', `${member(userId)}/credentials/toss`),
    transferAdmin: (toUserId: string) =>
      client.request<null>('POST', '/admin/members/transfer-admin', { toUserId }),
    catalog: () => client.request<ApiCredentialKind[]>('GET', '/admin/credential-kinds'),
    credentials: () => client.request<ApiCredentialSummary[]>('GET', '/admin/credentials'),
    replaceCredential: (kind: string, fields: Record<string, string>) =>
      client.request<ApiCredentialCheck>('PUT', credential(kind), { fields }),
    deleteCredential: (kind: string) => client.request<null>('DELETE', credential(kind)),
    recheckCredential: (kind: string) =>
      client.request<ApiCredentialCheck>('POST', `${credential(kind)}/recheck`, {}),
  }
}
