import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiUser } from '@renderer/generated/api-user'
import { accountApi } from '@renderer/data/api/account'
import { localClient } from '@renderer/data/client/LocalClient'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useSessionStore } from '@renderer/data/store/session'
import { StepUpGate, isStepUpRequired } from '@renderer/features/account/StepUpGate'
import { CredentialRow } from '@renderer/features/setup/CredentialRow'
import { TOSS_KIND } from '@renderer/features/setup/tossKind'
import { AppModal } from '@renderer/layout/AppModal'

/**
 * 조회 제한 모드의 토스 키 등록 모달(마법사 ③과 같은 안내, F19 4장).
 * 상단 배너·꺼진 영역·매수/매도 버튼이 모두 이 모달로 이어짐.
 * 검증·저장은 데몬이 하고(step-up 필요), 성공하면 세션 요약을 다시 받아 제한이 풀리며 화면 데이터를 전부 다시 받음.
 */
export function TossKeyModal({ user }: { readonly user: ApiUser }) {
  const close = useAppModalsStore((s) => s.close)
  const queryClient = useQueryClient()
  const [steppedUpAt, setSteppedUpAt] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)

  async function finishRegistration() {
    const generation = useSessionStore.getState().generation
    const me = await accountApi(localClient)
      .me()
      .catch(() => null)
    if (me === null) {
      setError('키는 저장했지만 세션 정보를 다시 불러오지 못했습니다. 다시 로그인하면 반영됩니다')
      return
    }
    if (!useSessionStore.getState().applyIfCurrent(generation, me)) return
    await queryClient.invalidateQueries()
    // 기다리는 동안 다른 모달이 열렸거나 사용자가 바뀌었으면 그 모달을 닫지 않음
    const isStillMine =
      useSessionStore.getState().generation === generation &&
      useAppModalsStore.getState().active === 'tossKey'
    if (isStillMine) close()
  }

  return (
    <AppModal kind="tossKey" title="🔑 토스증권 키 등록" subtitle={user.displayName}>
      <p className="lead">
        거래를 시작하려면 토스증권 Open API 인증키가 필요합니다. 시세·계좌·주문은 모두 이 키로 하며,
        키는 본인 계좌에만 쓰이고 admin을 포함해 누구도 값을 다시 볼 수 없습니다.
      </p>
      <StepUpGate
        reason="토스 키를 등록하려면"
        steppedUpAt={steppedUpAt}
        onSteppedUp={setSteppedUpAt}
      >
        <CredentialRow
          kind={TOSS_KIND}
          meta={undefined}
          verify={(fields) =>
            accountApi(localClient)
              .replaceToss(fields)
              .catch((e: unknown) => {
                if (isStepUpRequired(e)) setSteppedUpAt(null)
                throw e
              })
          }
          onVerified={() => void finishRegistration()}
        />
      </StepUpGate>
      {error !== null && (
        <p className="warn" role="alert">
          {error}
        </p>
      )}
      <div className="actions">
        <button type="button" onClick={close}>
          나중에
        </button>
      </div>
    </AppModal>
  )
}
