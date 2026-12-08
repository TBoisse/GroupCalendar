"""items.hidden: only the participants see the item

Revision ID: f3a9c1d7b264
Revises: e81b5f3a9d40
Create Date: 2026-12-07 14:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = 'f3a9c1d7b264'
down_revision: Union[str, Sequence[str], None] = 'e81b5f3a9d40'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column('items', sa.Column('hidden', sa.Boolean(), server_default='false', nullable=False))


def downgrade() -> None:
    op.drop_column('items', 'hidden')
