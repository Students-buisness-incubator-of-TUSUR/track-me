CREATE SCHEMA IF NOT EXISTS meeting_service;
CREATE SCHEMA IF NOT EXISTS backend;
CREATE TABLE IF NOT EXISTS backend.stream_report_gap (
    stream_id uuid, first_day date, next_start date
);
