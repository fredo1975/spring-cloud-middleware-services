--liquibase formatted sql

--changeset allocine:001-create-schema
CREATE SCHEMA IF NOT EXISTS "dvdtheque-allocine-service" AUTHORIZATION dvdtheque_user;