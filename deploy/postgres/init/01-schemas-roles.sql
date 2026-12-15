-- Schemas, ownership and grants. Roles/databases are created by 00-roles.sh.
-- Each <svc>_migrator owns schema <svc>_svc (DDL via Liquibase); <svc>_app gets DML only via default privileges.
-- No role has any right on another service's schema (research B2).
\set ON_ERROR_STOP on

-- Keycloak database: only its own role may connect.
REVOKE ALL ON DATABASE keycloak FROM PUBLIC;
GRANT CONNECT ON DATABASE keycloak TO keycloak;

\connect loan

REVOKE ALL ON DATABASE loan FROM PUBLIC;
REVOKE ALL ON SCHEMA public FROM PUBLIC;

-- customer
GRANT CONNECT ON DATABASE loan TO customer_migrator, customer_app;
CREATE SCHEMA customer_svc AUTHORIZATION customer_migrator;
REVOKE ALL ON SCHEMA customer_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA customer_svc TO customer_app;
ALTER ROLE customer_migrator IN DATABASE loan SET search_path = customer_svc;
ALTER ROLE customer_app IN DATABASE loan SET search_path = customer_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE customer_migrator IN SCHEMA customer_svc GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO customer_app;
ALTER DEFAULT PRIVILEGES FOR ROLE customer_migrator IN SCHEMA customer_svc GRANT USAGE, SELECT ON SEQUENCES TO customer_app;

-- loan
GRANT CONNECT ON DATABASE loan TO loan_migrator, loan_app;
CREATE SCHEMA loan_svc AUTHORIZATION loan_migrator;
REVOKE ALL ON SCHEMA loan_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA loan_svc TO loan_app;
ALTER ROLE loan_migrator IN DATABASE loan SET search_path = loan_svc;
ALTER ROLE loan_app IN DATABASE loan SET search_path = loan_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE loan_migrator IN SCHEMA loan_svc GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO loan_app;
ALTER DEFAULT PRIVILEGES FOR ROLE loan_migrator IN SCHEMA loan_svc GRANT USAGE, SELECT ON SEQUENCES TO loan_app;

-- scoring
GRANT CONNECT ON DATABASE loan TO scoring_migrator, scoring_app;
CREATE SCHEMA scoring_svc AUTHORIZATION scoring_migrator;
REVOKE ALL ON SCHEMA scoring_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA scoring_svc TO scoring_app;
ALTER ROLE scoring_migrator IN DATABASE loan SET search_path = scoring_svc;
ALTER ROLE scoring_app IN DATABASE loan SET search_path = scoring_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE scoring_migrator IN SCHEMA scoring_svc GRANT SELECT, INSERT ON TABLES TO scoring_app;
ALTER DEFAULT PRIVILEGES FOR ROLE scoring_migrator IN SCHEMA scoring_svc GRANT USAGE, SELECT ON SEQUENCES TO scoring_app;
-- scoring_app: never UPDATE/DELETE by default; extra grants (e.g. outbox/inbox) come from this service's Liquibase.

-- approval
GRANT CONNECT ON DATABASE loan TO approval_migrator, approval_app;
CREATE SCHEMA approval_svc AUTHORIZATION approval_migrator;
REVOKE ALL ON SCHEMA approval_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA approval_svc TO approval_app;
ALTER ROLE approval_migrator IN DATABASE loan SET search_path = approval_svc;
ALTER ROLE approval_app IN DATABASE loan SET search_path = approval_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE approval_migrator IN SCHEMA approval_svc GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO approval_app;
ALTER DEFAULT PRIVILEGES FOR ROLE approval_migrator IN SCHEMA approval_svc GRANT USAGE, SELECT ON SEQUENCES TO approval_app;

-- disbursement
GRANT CONNECT ON DATABASE loan TO disbursement_migrator, disbursement_app;
CREATE SCHEMA disbursement_svc AUTHORIZATION disbursement_migrator;
REVOKE ALL ON SCHEMA disbursement_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA disbursement_svc TO disbursement_app;
ALTER ROLE disbursement_migrator IN DATABASE loan SET search_path = disbursement_svc;
ALTER ROLE disbursement_app IN DATABASE loan SET search_path = disbursement_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE disbursement_migrator IN SCHEMA disbursement_svc GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO disbursement_app;
ALTER DEFAULT PRIVILEGES FOR ROLE disbursement_migrator IN SCHEMA disbursement_svc GRANT USAGE, SELECT ON SEQUENCES TO disbursement_app;

-- notification
GRANT CONNECT ON DATABASE loan TO notification_migrator, notification_app;
CREATE SCHEMA notification_svc AUTHORIZATION notification_migrator;
REVOKE ALL ON SCHEMA notification_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA notification_svc TO notification_app;
ALTER ROLE notification_migrator IN DATABASE loan SET search_path = notification_svc;
ALTER ROLE notification_app IN DATABASE loan SET search_path = notification_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE notification_migrator IN SCHEMA notification_svc GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO notification_app;
ALTER DEFAULT PRIVILEGES FOR ROLE notification_migrator IN SCHEMA notification_svc GRANT USAGE, SELECT ON SEQUENCES TO notification_app;

-- admin
GRANT CONNECT ON DATABASE loan TO admin_migrator, admin_app;
CREATE SCHEMA admin_svc AUTHORIZATION admin_migrator;
REVOKE ALL ON SCHEMA admin_svc FROM PUBLIC;
GRANT USAGE ON SCHEMA admin_svc TO admin_app;
ALTER ROLE admin_migrator IN DATABASE loan SET search_path = admin_svc;
ALTER ROLE admin_app IN DATABASE loan SET search_path = admin_svc;
ALTER DEFAULT PRIVILEGES FOR ROLE admin_migrator IN SCHEMA admin_svc GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO admin_app;
ALTER DEFAULT PRIVILEGES FOR ROLE admin_migrator IN SCHEMA admin_svc GRANT USAGE, SELECT ON SEQUENCES TO admin_app;
