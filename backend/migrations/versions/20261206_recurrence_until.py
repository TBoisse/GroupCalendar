"""items.recurrence_until: stopped repetitions keep their past occurrences

Revision ID: e81b5f3a9d40
Revises: c47d2e9a5b13
Create Date: 2026-12-06 16:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = 'e81b5f3a9d40'
down_revision: Union[str, Sequence[str], None] = 'c47d2e9a5b13'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column('items', sa.Column('recurrence_until', sa.Date(), nullable=True))


def downgrade() -> None:
    op.drop_column('items', 'recurrence_until')
