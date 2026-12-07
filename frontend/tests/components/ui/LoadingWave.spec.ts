import { mount } from '@vue/test-utils'
import LoadingWave from '@/components/ui/LoadingWave.vue'

describe('LoadingWave', () => {
  it('waves four squares one after another and says what is loading', () => {
    const wrapper = mount(LoadingWave, { props: { label: 'Loading media…' } })

    const squares = wrapper.findAll('i')
    expect(squares).toHaveLength(4)
    expect(squares.map(square => square.attributes('style'))).toEqual([0, 140, 280, 420].map(delay => `animation-delay: ${delay}ms;`))
    expect(wrapper.get('[role="status"]').text()).toBe('Loading media…')
    // Only read out, unless it is meant to be seen.
    expect(wrapper.get('.sr-only').text()).toBe('Loading media…')
    expect(mount(LoadingWave, { props: { label: 'Searching…', showLabel: true } }).find('.sr-only').exists()).toBe(false)
  })
})
