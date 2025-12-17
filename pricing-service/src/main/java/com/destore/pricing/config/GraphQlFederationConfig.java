package com.destore.pricing.config;

import org.springframework.boot.autoconfigure.graphql.GraphQlSourceBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.data.federation.FederationSchemaFactory;
import org.springframework.graphql.execution.ClassNameTypeResolver;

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
     * returned back into a GraphQL type. Matching is by class name, which already matches here.
     */
    private ClassNameTypeResolver entityTypeResolver() {
        ClassNameTypeResolver resolver = new ClassNameTypeResolver();
        return resolver;
    }
}
