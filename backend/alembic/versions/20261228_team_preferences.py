"""alert preferences and Kiswahili per business

Revision ID: 5b1f0c7a92de
Revises: 99598dd2805d
Create Date: 2026-12-28 19:20:00
"""

import sqlalchemy as sa

from alembic import op

revision = "5b1f0c7a92de"
down_revision = "99598dd2805d"
branch_labels = None
depends_on = None

COLUMNS = (
    ("businesses", "notify_calls"),
    ("businesses", "notify_bookings"),
    ("agent_configs", "kiswahili_enabled"),
)


def upgrade() -> None:
    for table, column in COLUMNS:
        op.add_column(
            table, sa.Column(column, sa.Boolean(), server_default=sa.true(), nullable=False)
        )


def downgrade() -> None:
    for table, column in COLUMNS:
        op.drop_column(table, column)
