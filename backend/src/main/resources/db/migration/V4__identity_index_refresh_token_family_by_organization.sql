-- Multi-tenancy (specification 8.4, sub-task 02.3.1): every index of an organization-owned table starts with
-- organization_id. Hibernate now adds "organization_id = ?" to every query on refresh_token, including the
-- "revoke the whole session" update by family_id, so the family index leads with organization_id too.
DROP INDEX ix_refresh_token_family;
CREATE INDEX ix_refresh_token_organization_family ON refresh_token (organization_id, family_id);
