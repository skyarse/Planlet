import unittest

from release_inputs import build_inputs


class ReleaseInputs(unittest.TestCase):
    workflow = """jobs:
  prepare:
    steps:
      - name: Determine release plan
        run: plan
      - run: verify
  packages:
    steps:
      - run: build
  security:
    uses: skyarse/ci-workflows/.github/workflows/trivy.yml@%s # v1.0.1
  android:
    steps:
      - run: assemble
""" % ("a" * 40)

    def test_planner_and_scanner_updates_do_not_publish(self):
        changed = self.workflow.replace("run: plan", "run: new-plan").replace(
            "a" * 40 + " # v1.0.1", "b" * 40 + " # v1.1.0"
        )
        self.assertEqual(build_inputs(self.workflow), build_inputs(changed))

    def test_package_changes_still_publish(self):
        for command in ("build", "assemble", "verify"):
            with self.subTest(command=command):
                changed = self.workflow.replace(command, command + " --new-option")
                self.assertNotEqual(build_inputs(self.workflow), build_inputs(changed))


if __name__ == "__main__":
    unittest.main()
