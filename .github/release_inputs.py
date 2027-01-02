"""Identify build-affecting changes in the Planlet workflow."""

import re


def build_inputs(workflow: str) -> str:
    # Release planning and the Trivy revision do not change the packages.
    # Preserve the remaining steps, global settings and all build commands.
    workflow = re.sub(
        r"(?m)^      - name: Determine release plan\n(?:        .*\n|\n)*",
        "",
        workflow,
    )
    return re.sub(
        r"(?m)^(    uses: skyarse/ci-workflows/\.github/workflows/trivy\.yml)@[a-f0-9]{40}(?: +#.*)?$",
        r"\1",
        workflow,
    )


def maintenance_only(history: str) -> bool:
    """Check all first-parent messages for workflow changes since the release."""
    messages = [msg for msg in history.split("\0") if msg.strip()]
    return bool(messages) and all("[skip release]" in msg.lower() for msg in messages)
