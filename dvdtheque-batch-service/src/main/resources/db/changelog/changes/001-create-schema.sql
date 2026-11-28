--liquibase formatted sql

--changeset batch:001-create-schema
CREATE SCHEMA IF NOT EXISTS "dvdtheque-batch-service" AUTHORIZATION dvdtheque_user;