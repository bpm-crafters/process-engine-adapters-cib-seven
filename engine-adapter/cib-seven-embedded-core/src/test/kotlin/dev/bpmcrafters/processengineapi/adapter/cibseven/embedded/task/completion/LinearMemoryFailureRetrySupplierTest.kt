package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.completion

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

internal class LinearMemoryFailureRetrySupplierTest {

  private val retrySupplier = LinearMemoryFailureRetrySupplier(retry = 3, retryTimeout = 5)

  @Test
  fun `counts the retries of a task down to zero`() {
    val retries = List(5) { retrySupplier.apply("task").retryCount }

    assertThat(retries).containsExactly(2, 1, 0, 0, 0)
  }

  @Test
  fun `starts again from the configured retries once a task is cleared`() {
    retrySupplier.apply("task")
    retrySupplier.apply("task")

    retrySupplier.clear("task")

    assertThat(retrySupplier.apply("task").retryCount).isEqualTo(2)
  }

  @Test
  fun `reading the retry timeout does not consume a retry`() {
    assertThat(retrySupplier.retryTimeout("task")).isEqualTo(5)

    assertThat(retrySupplier.apply("task").retryCount).isEqualTo(2)
  }

  @Test
  fun `forgets the least recently used task above ten thousand tracked tasks`() {
    retrySupplier.apply("oldest")
    repeat(10_000) { retrySupplier.apply("task-$it") }

    assertThat(retrySupplier.apply("oldest").retryCount).isEqualTo(2)
    assertThat(retrySupplier.apply("task-9999").retryCount).isEqualTo(1)
  }

  @Test
  fun `counts concurrent failures of one task without losing any`() {
    val supplier = LinearMemoryFailureRetrySupplier(retry = 1_001, retryTimeout = 5)
    val pool = Executors.newFixedThreadPool(8)

    repeat(1_000) { pool.submit { supplier.apply("task") } }
    pool.shutdown()
    pool.awaitTermination(10, SECONDS)

    assertThat(supplier.apply("task").retryCount).isEqualTo(0)
  }
}
