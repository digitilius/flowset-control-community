package io.flowset.control.service.cmmn;

import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.service.ItemListLoadContext;
import io.jmix.core.Sort;

/**
 * Context to load case definitions with pagination, sort and filter options.
 */
public class CaseDefinitionLoadContext extends ItemListLoadContext<CaseDefinitionFilter> {

    public CaseDefinitionLoadContext setFilter(CaseDefinitionFilter filter) {
        this.filter = filter;
        return this;
    }

    public CaseDefinitionLoadContext setFirstResult(Integer firstResult) {
        this.firstResult = firstResult;
        return this;
    }

    public CaseDefinitionLoadContext setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
        return this;
    }

    public CaseDefinitionLoadContext setSort(Sort sort) {
        this.sort = sort;
        return this;
    }
}