import { Tooltip } from 'antd'
import { InfoCircleOutlined } from './icons'

/** An info sign next to a label that explains it: with the mouse, by touch and with the keyboard. */
export function InfoHint({ about, text }: { about: string; text: string }) {
  return (
    <Tooltip title={text} trigger={['hover', 'focus', 'click']}>
      <button
        type="button"
        className="workix-plain-button workix-info-hint"
        aria-label={`What ${about.toLowerCase()} means: ${text}`}
      >
        <InfoCircleOutlined />
      </button>
    </Tooltip>
  )
}
