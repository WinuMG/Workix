import { CheckOutlined, CloseOutlined } from '@ant-design/icons'
import { Button, Flex } from 'antd'
import { useState } from 'react'
import { AcceptDialog, RejectDialog } from './RecommendationDialogs'
import type { Recommendation } from './recommendationsApi'

/** Accept and reject, for someone who may decide this recommendation now; nothing for everyone else. */
export function ReviewButtons({
  recommendation,
  size,
}: {
  recommendation: Recommendation
  size?: 'small'
}) {
  const [dialog, setDialog] = useState<'accept' | 'reject' | null>(null)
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
      <AcceptDialog recommendation={recommendation} open={dialog === 'accept'} onClose={close} />
      <RejectDialog recommendation={recommendation} open={dialog === 'reject'} onClose={close} />
    </>
  )
}
