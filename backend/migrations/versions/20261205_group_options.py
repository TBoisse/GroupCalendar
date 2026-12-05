"""group options: auto_list, edit_policy

Revision ID: 5d1f0c2a7e91
Revises: b38caac59b8c
Create Date: 2026-12-05 10:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '5d1f0c2a7e91'
down_revision: Union[str, Sequence[str], None] = 'b38caac59b8c'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column('groups', sa.Column('auto_list', sa.Boolean(), server_default='true', nullable=False))
    op.add_column('groups', sa.Column('edit_policy', sa.String(length=7), server_default='all', nullable=False))


def downgrade() -> None:
    op.drop_column('groups', 'edit_policy')
    op.drop_column('groups', 'auto_list')
