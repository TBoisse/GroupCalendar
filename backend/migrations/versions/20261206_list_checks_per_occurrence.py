"""list checks per occurrence: checked_lines becomes {day | "once": [lines]}

Revision ID: c47d2e9a5b13
Revises: 8a3e6b4c1f27
Create Date: 2026-12-06 14:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = 'c47d2e9a5b13'
down_revision: Union[str, Sequence[str], None] = '8a3e6b4c1f27'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None

items = sa.table('items', sa.column('id', sa.Integer), sa.column('recurrence', sa.String), sa.column('start_at', sa.DateTime), sa.column('checked_lines', sa.JSON))


def upgrade() -> None:
    op.alter_column('items', 'checked_lines', server_default='{}')
    bind = op.get_bind()
    for row in bind.execute(sa.select(items)).all():
        lines = row.checked_lines
        if isinstance(lines, list):
            key = 'once' if row.recurrence == 'none' else row.start_at.date().isoformat()
            bind.execute(items.update().where(items.c.id == row.id).values(checked_lines={key: lines} if lines else {}))


def downgrade() -> None:
    op.alter_column('items', 'checked_lines', server_default='[]')
    bind = op.get_bind()
    for row in bind.execute(sa.select(items)).all():
        lines = sorted({i for v in (row.checked_lines or {}).values() for i in v}) if isinstance(row.checked_lines, dict) else row.checked_lines
        bind.execute(items.update().where(items.c.id == row.id).values(checked_lines=lines))
