CREATE TABLE "issue_terms" (
	"issue_id" text NOT NULL,
	"group_no" integer NOT NULL,
	"pos" integer NOT NULL,
	"term" text NOT NULL,
	CONSTRAINT "issue_terms_pk" PRIMARY KEY("issue_id","group_no","pos"),
	CONSTRAINT "issue_terms_group_range" CHECK ("issue_terms"."group_no" BETWEEN 0 AND 1),
	CONSTRAINT "issue_terms_pos_range" CHECK ("issue_terms"."pos" BETWEEN 0 AND 2)
);

--> statement-breakpoint
ALTER TABLE "issue_terms" ENABLE ROW LEVEL SECURITY;
--> statement-breakpoint
ALTER TABLE "issue_terms" ADD CONSTRAINT "issue_terms_issue_id_issues_id_fk" FOREIGN KEY ("issue_id") REFERENCES "public"."issues"("id") ON DELETE cascade ON UPDATE no action;
