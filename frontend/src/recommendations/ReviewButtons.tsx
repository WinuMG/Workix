import { CheckOutlined, CloseOutlined, SafetyCertificateOutlined } from '@ant-design/icons'
import { Button, Flex } from 'antd'
import { useState } from 'react'
import { AcceptDialog, ConfirmEffectDialog, RejectDialog } from './RecommendationDialogs'
import type { Recommendation } from './recommendationsApi'

/**
 * What the logged-in user may decide now: accept or reject a new recommendation, or confirm the result of a completed
 * one. Nothing for everyone else.
 */
export function ReviewButtons({
  recommendation,
  size,
}: {
  recommendation: Recommendation
  size?: 'small'
}) {
  const [dialog, setDialog] = useState<'accept' | 'reject' | 'confirm' | null>(null)
  const close = () => setDialog(null)

  return (
    <>
      {recommendation.mayReview && (
        <Flex gap={8}>
          <Button
            type="primary"
            size={size}
            icon={<CheckOutlined />}
            aria-label={`Accept ${recommendation.numberLabel}`}
            onClick={() => setDialog('accept')}
          >
            Accept
          </Button>
          <Button
            size={size}
            icon={<CloseOutlined />}
            aria-label={`Reject ${recommendation.numberLabel}`}
            onClick={() => setDialog('reject')}
          >
            Reject
          </Button>
        </Flex>
      )}
      {recommendation.mayConfirm && (
        <Button
          type="primary"
          size={size}
          icon={<SafetyCertificateOutlined />}
          aria-label={`Confirm the result of ${recommendation.numberLabel}`}
          onClick={() => setDialog('confirm')}
        >
          Confirm result
        </Button>
      )}
      <AcceptDialog recommendation={recommendation} open={dialog === 'accept'} onClose={close} />
      <RejectDialog recommendation={recommendation} open={dialog === 'reject'} onClose={close} />
      <ConfirmEffectDialog
        recommendation={recommendation}
        open={dialog === 'confirm'}
        onClose={close}
      />
    </>
  )
}
