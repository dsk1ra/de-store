package com.destore.analytics.config;

import org.springframework.boot.autoconfigure.graphql.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.data.federation.FederationSchemaFactory;
import org.springframework.graphql.execution.ClassNameTypeResolver;
import com.destore.analytics.graphql.AnalyticsGraphQlController;

/**
 * Turns this service into a federation subgraph: the schema gains the _entities and
 * _service fields the router needs, and @EntityMapping methods become entity resolvers.
 */
@Configuration
public class GraphQlFederationConfig {

    @Bean
    public FederationSchemaFactory federationSchemaFactory() {
        FederationSchemaFactory factory = new FederationSchemaFactory();
        factory.setTypeResolver(entityTypeResolver());
        return factory;
    }

    @Bean
    public GraphQlSourceBuilderCustomizer federationCustomizer(FederationSchemaFactory factory) {
        return builder -> builder.schemaFactory(factory::createGraphQLSchema);
    }

    /**
     * _entities is a union, so resolving it means turning whatever an entity resolver
     * returned back into a GraphQL type. Matching is by class name, so the sales view has to be pointed at the shared Product type.
     */
    private ClassNameTypeResolver entityTypeResolver() {
        ClassNameTypeResolver resolver = new ClassNameTypeResolver();
        resolver.addMapping(AnalyticsGraphQlController.ProductSalesView.class, "Product");
        return resolver;
    }
}
