--liquibase formatted sql
--changeset trackme:SBI-972
ALTER TABLE sso.users ADD COLUMN meeting_reminders_enabled BOOLEAN NOT NULL DEFAULT TRUE;
--rollback ALTER TABLE sso.users DROP COLUMN meeting_reminders_enabled;
