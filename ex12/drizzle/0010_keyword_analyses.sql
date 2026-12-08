CREATE TABLE "keyword_analyses" (
	"id" text PRIMARY KEY NOT NULL,
	"keyword" text NOT NULL,
	"normalized" text NOT NULL,
	"days" integer NOT NULL,
	"from_date" date NOT NULL,
	"to_date" date NOT NULL,
	"input_hash" text NOT NULL,
	"model" text NOT NULL,
	"body" jsonb NOT NULL,
	"event_ids" text[] DEFAULT '{}' NOT NULL,
	"sections" text[] DEFAULT '{}' NOT NULL,
	"stat_days" integer NOT NULL,
	"stat_events" integer NOT NULL,
	"stat_sources" integer NOT NULL,
	"chars" integer NOT NULL,
	"input_tokens" integer DEFAULT 0 NOT NULL,
	"output_tokens" integer DEFAULT 0 NOT NULL,
	"created_at" timestamp with time zone DEFAULT now() NOT NULL,
	CONSTRAINT "keyword_analyses_days" CHECK ("keyword_analyses"."days" IN (7, 30))
);
--> statement-breakpoint
ALTER TABLE "keyword_analyses" ENABLE ROW LEVEL SECURITY;--> statement-breakpoint
CREATE INDEX "keyword_analyses_lookup" ON "keyword_analyses" USING btree ("normalized","days","created_at" DESC NULLS LAST);