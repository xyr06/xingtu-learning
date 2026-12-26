CREATE TABLE IF NOT EXISTS material_page (
 material_id VARCHAR(48) NOT NULL, file_rev CHAR(64) NOT NULL, page_no INT NOT NULL,
 route VARCHAR(16) NOT NULL, state VARCHAR(16) NOT NULL, regions JSON NOT NULL,
 PRIMARY KEY(material_id,file_rev,page_no)
);
CREATE TABLE IF NOT EXISTS project_material (
 project_id VARCHAR(48) NOT NULL, material_id VARCHAR(48) NOT NULL, file_rev CHAR(64) NOT NULL,
 settings JSON NOT NULL, PRIMARY KEY(project_id,material_id,file_rev)
);
