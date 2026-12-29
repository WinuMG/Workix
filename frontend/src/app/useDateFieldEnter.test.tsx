import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Button, DatePicker, Form, Input } from 'antd'
import { expect, test, vi } from 'vitest'
import { renderWithProviders } from '../test/utils'

test('Enter in a date field takes the date but does not send the form', async () => {
  const onFinish = vi.fn<(values: unknown) => void>()
  renderWithProviders(
    <Form onFinish={onFinish}>
      <Form.Item label="Title" name="title">
        <Input />
      </Form.Item>
      <Form.Item label="Due" name="due">
        <DatePicker format="YYYY-MM-DD" />
      </Form.Item>
      <Button htmlType="submit">Save</Button>
    </Form>,
  )

  const due = screen.getByLabelText('Due')
  await userEvent.type(due, '2026-11-20{Enter}')
  expect(due).toHaveValue('2026-11-20')
  expect(onFinish).not.toHaveBeenCalled()

  // Other fields still send the form with Enter, as people expect.
  await userEvent.type(screen.getByLabelText('Title'), 'Lubrication{Enter}')
  await vi.waitFor(() => expect(onFinish).toHaveBeenCalledTimes(1))
})
