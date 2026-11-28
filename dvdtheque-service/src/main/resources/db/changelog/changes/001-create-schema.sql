--liquibase formatted sql

--changeset dvdtheque:001-create-schema
CREATE SCHEMA IF NOT EXISTS "dvdtheque-service" AUTHORIZATION dvdtheque_user;