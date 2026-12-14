-- One transactional revision per snapshot, shared by all API instances.
CREATE TABLE public.catalogue_revision (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    trips bigint NOT NULL DEFAULT 0,
    locations bigint NOT NULL DEFAULT 0
);
INSERT INTO public.catalogue_revision DEFAULT VALUES;
GRANT SELECT ON public.catalogue_revision TO "${app_role}";

CREATE FUNCTION public.advance_catalogue_revision() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog AS $$
BEGIN
    UPDATE public.catalogue_revision
       SET trips = trips + 1,
           locations = locations + CASE WHEN TG_TABLE_NAME = 'locations' THEN 1 ELSE 0 END;
    RETURN NULL;
END;
$$;
REVOKE ALL ON FUNCTION public.advance_catalogue_revision() FROM PUBLIC;

-- Statement triggers also cover bulk loads, direct SQL and rolling upgrades.
CREATE TRIGGER locations_revision AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE ON public.locations
    FOR EACH STATEMENT EXECUTE FUNCTION public.advance_catalogue_revision();
CREATE TRIGGER routes_revision AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE ON public.routes
    FOR EACH STATEMENT EXECUTE FUNCTION public.advance_catalogue_revision();
CREATE TRIGGER operators_revision AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE ON public.bus_operators
    FOR EACH STATEMENT EXECUTE FUNCTION public.advance_catalogue_revision();
CREATE TRIGGER vehicles_revision AFTER INSERT OR UPDATE OR DELETE OR TRUNCATE ON public.vehicles
    FOR EACH STATEMENT EXECUTE FUNCTION public.advance_catalogue_revision();
