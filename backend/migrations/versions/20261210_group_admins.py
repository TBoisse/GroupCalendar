"""memberships.is_admin: admins manage the group settings and the other admins

Revision ID: 9c2b7e4a1d58
Revises: f3a9c1d7b264
Create Date: 2026-12-10 10:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '9c2b7e4a1d58'
down_revision: Union[str, Sequence[str], None] = 'f3a9c1d7b264'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    # Every member of an existing group becomes admin; members who join later are not
    op.add_column('memberships', sa.Column('is_admin', sa.Boolean(), server_default='true', nullable=False))
    op.alter_column('memberships', 'is_admin', server_default='false')


def downgrade() -> None:
    op.drop_column('memberships', 'is_admin')
