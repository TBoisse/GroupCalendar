"""list items: checked_lines

Revision ID: 8a3e6b4c1f27
Revises: 5d1f0c2a7e91
Create Date: 2026-12-06 10:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '8a3e6b4c1f27'
down_revision: Union[str, Sequence[str], None] = '5d1f0c2a7e91'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column('items', sa.Column('checked_lines', sa.JSON(), server_default='[]', nullable=False))


def downgrade() -> None:
    op.drop_column('items', 'checked_lines')
