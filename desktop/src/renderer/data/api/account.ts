import type { ApiCredentialCheck } from '@renderer/generated/api-credential-check'
import type { ApiNotificationPreferences } from '@renderer/generated/api-notification-preferences'
import type { ApiProfileUpdate } from '@renderer/generated/api-profile-update'
import type { ApiTotpEnrollment } from '@renderer/generated/api-totp-enrollment'
import type { ApiProfile } from '@renderer/generated/api-profile'
import type { Client } from '../client/Client'

export interface PasswordChange {
  readonly currentPassword: string
  readonly newPassword: string
  readonly newPasswordConfirmation: string
}

/** 본인 계정(`/me`). 본인 세션만. 키 값은 보내기만 하고 돌아오지 않음. */
export function accountApi(client: Client) {
  return {
    me: () => client.request<ApiProfile>('GET', '/me'),
    updateProfile: (update: ApiProfileUpdate) =>
      client.request<ApiProfile>('PUT', '/me/profile', update),
    changePassword: (change: PasswordChange) => client.request<null>('PUT', '/me/password', change),
    startTotp: (currentCode: string) =>
      client.request<ApiTotpEnrollment>('POST', '/me/totp', { currentCode }),
    confirmTotp: (code: string) => client.request<null>('POST', '/me/totp/confirm', { code }),
    /** step-up 뒤에만 허용됨. 새 복구 코드 8개는 이 응답에만 있음. */
    reissueRecoveryCodes: () =>
      client.request<{ codes: string[] }>('POST', '/me/recovery-codes', {}),
    /** 본인 토스 키 등록·교체. step-up 뒤에만 허용됨. */
    replaceToss: (fields: Record<string, string>) =>
      client.request<ApiCredentialCheck>('PUT', '/me/credentials/toss', { fields }),
    notifications: () => client.request<ApiNotificationPreferences>('GET', '/me/notifications'),
    saveNotifications: (preferences: ApiNotificationPreferences) =>
      client.request<ApiNotificationPreferences>('PUT', '/me/notifications', preferences),
  }
}
