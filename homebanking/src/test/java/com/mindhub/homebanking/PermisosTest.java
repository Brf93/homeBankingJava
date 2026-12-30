package com.mindhub.homebanking;

import com.mindhub.homebanking.models.*;
import com.mindhub.homebanking.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Quien no inicio sesion no lee datos, y cada cliente solo llega a los suyos.
@SpringBootTest
@AutoConfigureMockMvc
class PermisosTest {
    @Autowired MockMvc mvc;
    @Autowired ClientRepository clients;
    @Autowired AccountRepository accounts;
    @Autowired CardRepository cards;
    @Autowired PasswordEncoder encoder;

    @BeforeEach
    void datos() {
        if (clients.findByEmail("admin@admin.com") != null) return;
        crear("admin@admin.com", "VIN-1");
        crear("ana@test.com", "VIN-2");
        crear("beto@test.com", "VIN-3");
    }

    private void crear(String email, String numero) {
        Client c = clients.save(new Client("Nombre", "Apellido", email, GenderType.OTHER, true, encoder.encode("clave"), "avatar"));
        Account a = new Account(numero, LocalDateTime.now(), 100.00, AccountType.SAVINGS, true);
        c.addAccount(a);
        accounts.save(a);
        Card t = new Card("Nombre Apellido", CardType.DEBIT, CardColor.GOLD, "0000 " + numero, 123, LocalDate.now().plusYears(5), LocalDate.now(), true);
        t.setClient(c);
        a.addCard(t);
        cards.save(t);
    }

    private MockHttpSession entrar(String email) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/login").param("email", email).param("password", "clave"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/clients", "/api/clients/1", "/api/clients/1/", "/api/clients/current", "/api/clients/current/", "/api/clients/cards",
            "/api/accounts", "/api/accounts/1", "/api/transaction", "/api/transaction/1", "/api/loans",
            "/rest", "/rest/clients", "/rest/clients/1", "/rest/cards", "/rest/accounts", "/rest/profile"})
    void sinSesionNoSeLeeNada(String ruta) throws Exception {
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
    }

    @Test
    void sinSesionNoSeModificaNada() throws Exception {
        long id = clients.findByEmail("ana@test.com").getId();
        mvc.perform(patch("/rest/clients/" + id).contentType("application/json").content("{\"firstName\":\"X\"}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/rest/clients/" + id)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/pay/loan").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/clients", "/api/clients/1", "/api/clients/cards", "/api/accounts", "/api/transaction", "/rest/clients"})
    void unClienteNoLeeLoDeTodos(String ruta) throws Exception {
        mvc.perform(get(ruta).session(entrar("ana@test.com"))).andExpect(status().isForbidden());
    }

    @Test
    void unClienteLeeLoSuyoSinSuClave() throws Exception {
        MockHttpSession s = entrar("ana@test.com");
        for (String ruta : new String[]{"/api/clients/current", "/api/clients/current/"})
            mvc.perform(get(ruta).session(s)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.email", is("ana@test.com"))).andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(get("/api/loans").session(s)).andExpect(status().isOk());
    }

    @Test
    void elAdministradorLeeTodoSinVerClaves() throws Exception {
        MockHttpSession s = entrar("admin@admin.com");
        for (String ruta : new String[]{"/api/clients", "/api/accounts", "/rest/clients"})
            mvc.perform(get(ruta).session(s)).andExpect(status().isOk()).andExpect(content().string(not(containsString("bcrypt"))));
    }

    @Test
    void registrarseConOtraMayusculaNoDaPermisosDeAdministrador() throws Exception {
        mvc.perform(registro("ADMIN@admin.com")).andExpect(status().isForbidden());
        assertNull(clients.findByEmail("ADMIN@admin.com"));
    }

    @Test
    void elRegistroSigueAbiertoYSePuedeEntrar() throws Exception {
        mvc.perform(registro("Nuevo@Inventado.com")).andExpect(status().isCreated());
        mvc.perform(get("/api/clients/current").session(entrar("NUEVO@inventado.com"))).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder registro(String email) {
        return post("/api/clients").param("firstName", "N").param("lastName", "A").param("genderType", "OTHER")
                .param("enabled", "true").param("email", email).param("password", "clave").param("avatar", "a");
    }

    @Test
    void nadieDaDeBajaTarjetasAjenas() throws Exception {
        Card deBeto = cards.findByNumber("0000 VIN-3"), deAna = cards.findByNumber("0000 VIN-2");
        MockHttpSession s = entrar("ana@test.com");
        mvc.perform(post("/api/clients/current/cards/delete").session(s).param("cardId", "" + deBeto.getId())).andExpect(status().isForbidden());
        assertTrue(cards.findByNumber("0000 VIN-3").isEnabled());
        mvc.perform(post("/api/clients/current/cards/delete").session(s).param("cardId", "" + deAna.getId())).andExpect(status().isCreated());
        assertFalse(cards.findByNumber("0000 VIN-2").isEnabled());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/web/Index.html", "/web/registration.html", "/web/Index.js"})
    void lasPaginasSiguenAbiertas(String ruta) throws Exception {
        mvc.perform(get(ruta)).andExpect(status().isOk());
    }
}
