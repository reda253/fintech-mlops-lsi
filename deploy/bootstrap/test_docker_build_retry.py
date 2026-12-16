import unittest
from unittest.mock import Mock

from docker_build_retry import build


RATE_LIMIT = (
    "#18 wget: server returned error: HTTP/1.1 429 Too Many Requests\n"
    "#18 wget: Failed to fetch https://repo.maven.apache.org/maven2/"
    "org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip\n"
)
COMMAND = ["docker", "build", "-t", "fixture:test", "services"]


class BuildRetryTests(unittest.TestCase):
    def test_success_without_retry(self):
        runner, sleep = Mock(return_value=(0, "built")), Mock()
        self.assertEqual(build(COMMAND, runner, sleep), 0)
        runner.assert_called_once_with(COMMAND)
        sleep.assert_not_called()

    def test_transient_rate_limit_then_success(self):
        runner = Mock(side_effect=[(1, RATE_LIMIT), (0, "built")])
        sleep = Mock()
        self.assertEqual(build(COMMAND, runner, sleep), 0)
        self.assertEqual(runner.call_count, 2)
        sleep.assert_called_once_with(10)

    def test_persistent_rate_limit_fails_after_three_attempts(self):
        runner, sleep = Mock(return_value=(7, RATE_LIMIT)), Mock()
        self.assertEqual(build(COMMAND, runner, sleep), 7)
        self.assertEqual(runner.call_count, 3)
        self.assertEqual([call.args for call in sleep.call_args_list], [(10,), (30,)])

    def test_other_failures_are_not_retried(self):
        for output in ("Tests run: 4, Failures: 1", "CRITICAL vulnerability", "compile failed",
                       "https://auth.docker.io/token: 401 Unauthorized: incorrect username or password",
                       "https://auth.docker.io/token: 429 Too Many Requests"):
            runner, sleep = Mock(return_value=(2, output)), Mock()
            self.assertEqual(build(COMMAND, runner, sleep), 2)
            runner.assert_called_once()
            sleep.assert_not_called()

    def test_unrelated_or_incomplete_signature_is_not_retried(self):
        for output in (RATE_LIMIT.replace("repo.maven.apache.org", "example.org"),
                       RATE_LIMIT.replace("429 Too Many Requests", "403 Forbidden"),
                       RATE_LIMIT.replace("3.9.16-bin", "3.9.15-bin")):
            runner, sleep = Mock(return_value=(1, output)), Mock()
            self.assertEqual(build(COMMAND, runner, sleep), 1)
            runner.assert_called_once()
            sleep.assert_not_called()

    def test_failure_after_retry_is_preserved(self):
        runner = Mock(side_effect=[(1, RATE_LIMIT), (9, "Tests failed")])
        self.assertEqual(build(COMMAND, runner, Mock()), 9)
        self.assertEqual(runner.call_count, 2)

    def test_reject_other_commands(self):
        runner = Mock()
        for command in ([], ["docker", "push", "fixture:test"], ["sh", "-c", "docker build ."]):
            with self.assertRaises(ValueError):
                build(command, runner, Mock())
        runner.assert_not_called()


if __name__ == "__main__":
    unittest.main()
