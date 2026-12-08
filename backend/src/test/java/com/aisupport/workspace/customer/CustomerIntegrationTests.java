package com.aisupport.workspace.customer;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aisupport.workspace.support.AbstractIntegrationTest;
import com.aisupport.workspace.support.TestUsers;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Task 4.1 (FR-CUS-1..3): customers API through the real security chain and database. */
@Transactional
class CustomerIntegrationTests extends AbstractIntegrationTest {

    private static final String CUSTOMERS = "/api/v1/customers";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestUsers testUsers;

    @Autowired
    private CustomerRepository customers;

    private String agentBearer;

    @BeforeEach
    void signInAsAgent() {
        agentBearer = testUsers.bearer(testUsers.agent());
    }

    private ResultActions call(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, agentBearer));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return call(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Customer existing(String name, String email, String company) {
        Customer customer = new Customer(name, email);
        customer.setCompany(company);
        return customers.saveAndFlush(customer);
    }

    @Test
    void agentCreatesACustomerWithNormalizedEmail() throws Exception {
        send(post(CUSTOMERS), """
                {"name":" Dana Lee ","email":"Dana.Lee@Example.com","company":"Acme","phone":" "}""")
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString(CUSTOMERS + "/")))
                .andExpect(jsonPath("$.name").value("Dana Lee"))
                .andExpect(jsonPath("$.email").value("dana.lee@example.com"))
                .andExpect(jsonPath("$.company").value("Acme"))
                .andExpect(jsonPath("$.phone").doesNotExist());
    }

    @Test
    void duplicateEmailIs409() throws Exception {
        existing("Dana", "dana-dup@example.com", null);

        send(post(CUSTOMERS), """
                {"name":"Other","email":"DANA-DUP@example.com"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A customer with this email already exists"));
    }

    @Test
    void invalidCustomerIs400() throws Exception {
        send(post(CUSTOMERS), """
                {"name":"","email":"nope","phone":"%s"}""".formatted("1".repeat(41)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("email")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("phone")));
    }

    @Test
    void getAndUpdate() throws Exception {
        Customer customer = existing("Dana", "dana-upd@example.com", "Acme");

        call(get(CUSTOMERS + "/" + customer.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.company").value("Acme"));
        send(put(CUSTOMERS + "/" + customer.getId()), """
                {"name":"Dana Lee","email":"dana-new@example.com","phone":"+1 555 0100"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Dana Lee"))
                .andExpect(jsonPath("$.email").value("dana-new@example.com"))
                .andExpect(jsonPath("$.company").doesNotExist())
                .andExpect(jsonPath("$.phone").value("+1 555 0100"));
    }

    @Test
    void updateKeepingTheSameEmailIsFineButTakingAnotherCustomersIs409() throws Exception {
        Customer dana = existing("Dana", "dana-keep@example.com", null);
        existing("Sam", "sam-taken@example.com", null);

        send(put(CUSTOMERS + "/" + dana.getId()), """
                {"name":"Dana Renamed","email":"Dana-Keep@example.com"}""").andExpect(status().isOk());
        send(put(CUSTOMERS + "/" + dana.getId()), """
                {"name":"Dana","email":"sam-taken@example.com"}""").andExpect(status().isConflict());
    }

    @Test
    void unknownCustomerIs404() throws Exception {
        call(get(CUSTOMERS + "/999999999")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Customer 999999999 not found"));
    }

    @Test
    void searchMatchesNameEmailOrCompanyCaseInsensitively() throws Exception {
        Customer byName = existing("Zebulon Quarterman", "zq@example.com", null);
        Customer byEmail = existing("Other Person", "quarterman.mail@example.com", null);
        Customer byCompany = existing("Third Person", "third@example.com", "QUARTERMAN Ltd");
        Customer unrelated = existing("Unrelated", "unrelated@example.com", "Acme");

        String body = call(get(CUSTOMERS).param("q", "quarterman").param("size", "100"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        org.assertj.core.api.Assertions.assertThat(JsonPath.<java.util.List<Integer>>read(body, "$.content[*].id"))
                .contains(byName.getId().intValue(), byEmail.getId().intValue(), byCompany.getId().intValue())
                .doesNotContain(unrelated.getId().intValue());
    }

    @Test
    void searchTreatsWildcardsLiterally() throws Exception {
        Customer literal = existing("Promo 100% Club", "promo@example.com", null);
        Customer other = existing("Promo 1000 Club", "promo1000@example.com", null);

        call(get(CUSTOMERS).param("q", "100%").param("size", "100"))
                .andExpect(jsonPath("$.content[*].id", hasItem(literal.getId().intValue())))
                .andExpect(jsonPath("$.content[*].id", not(hasItem(other.getId().intValue()))));
    }

    @Test
    void searchRejectsUnknownSortFields() throws Exception {
        call(get(CUSTOMERS).param("sort", "phone")).andExpect(status().isBadRequest());
    }

    @Test
    void anonymousIs401() throws Exception {
        mvc.perform(get(CUSTOMERS)).andExpect(status().isUnauthorized());
    }
}
