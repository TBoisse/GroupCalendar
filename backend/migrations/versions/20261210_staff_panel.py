"""Staff panel: users.is_staff / suspended_at / created_at / last_seen_at, creation dates, visitor counts

Revision ID: 4e8d1a6c3f92
Revises: 9c2b7e4a1d58
Create Date: 2026-12-10 15:00:00

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '4e8d1a6c3f92'
down_revision: Union[str, Sequence[str], None] = '9c2b7e4a1d58'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.add_column('users', sa.Column('is_staff', sa.Boolean(), server_default='false', nullable=False))
    op.add_column('users', sa.Column('suspended_at', sa.DateTime(), nullable=True))
    op.add_column('users', sa.Column('last_seen_at', sa.DateTime(), nullable=True))
    # Existing rows were created on an unknown date: they get the migration's date
    for table in ('users', 'groups', 'items'):
        op.add_column(table, sa.Column('created_at', sa.DateTime(), server_default=sa.func.now(), nullable=False))
    op.create_index('ix_items_created_at', 'items', ['created_at'])
    op.create_table(
        'visits',
        sa.Column('day', sa.Date(), nullable=False),
        sa.Column('visitor', sa.String(length=64), nullable=False),
        sa.Column('signed_in', sa.Boolean(), nullable=False),
        sa.PrimaryKeyConstraint('day', 'visitor'),
    )
    op.create_table(
        'daily_visits',
        sa.Column('day', sa.Date(), nullable=False),
        sa.Column('visitors', sa.Integer(), nullable=False),
        sa.Column('signed_in', sa.Integer(), nullable=False),
        sa.PrimaryKeyConstraint('day'),
    )


def downgrade() -> None:
    op.drop_table('daily_visits')
    op.drop_table('visits')
    op.drop_index('ix_items_created_at', table_name='items')
    for table in ('items', 'groups', 'users'):
        op.drop_column(table, 'created_at')
    op.drop_column('users', 'last_seen_at')
    op.drop_column('users', 'suspended_at')
    op.drop_column('users', 'is_staff')
