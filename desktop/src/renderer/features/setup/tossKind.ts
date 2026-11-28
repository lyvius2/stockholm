import type { ApiCredentialKind } from '@renderer/generated/api-credential-kind'

/** 토스증권 키 입력 행의 종류 정의. 마법사 ③·회원정보 변경·조회 제한 모드의 등록 모달이 같은 정의를 공유함. */
export const TOSS_KIND: ApiCredentialKind = {
  kind: 'TOSS',
  group: 'BROKER',
  scope: 'USER',
  required: true,
  fields: ['CLIENT_ID', 'CLIENT_SECRET'],
  isSecret: true,
  isLlm: false,
}
