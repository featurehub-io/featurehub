-- resource is a reserved word in Oracle, whose 1.49 makes these columns with this name
alter table fh_mcp_auth_code rename column resource to resource_uri;
alter table fh_mcp_pending_request rename column resource to resource_uri;
