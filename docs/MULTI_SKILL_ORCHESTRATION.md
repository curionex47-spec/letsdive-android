# Multi Skill Orchestration

Phase 12 (Skills B-H), 2026-12-19. WorkflowPlanner composes selected chain into DAG nodes with dependencies by category order, resource locks (app/external-send), idempotency keys, parallel-safe batches, cycle check, dynamic replanning via recorded SkillSwitcher handoffs preserving todo/completed/next action.
