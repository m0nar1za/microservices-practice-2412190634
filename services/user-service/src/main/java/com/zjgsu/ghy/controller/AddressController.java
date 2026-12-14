package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.model.Address;
import com.zjgsu.ghy.repository.AddressRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users/{userId}/addresses")
public class AddressController {

    private final AddressRepository repository;

    public AddressController(AddressRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<Address> list(@PathVariable Long userId) {
        return repository.findByUserIdOrderByIdAsc(userId);
    }

    @PostMapping
    public Address create(@PathVariable Long userId, @RequestBody Address address) {
        if (address.getReceiver() == null || address.getReceiver().isBlank()
                || address.getPhone() == null || address.getPhone().isBlank()
                || address.getDetail() == null || address.getDetail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "receiver, phone and detail are required");
        }
        address.setId(null);
        address.setUserId(userId);
        if (address.getDefaultAddress() == null) {
            address.setDefaultAddress(false);
        }
        return repository.save(address);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long userId, @PathVariable Long id) {
        Address address = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "address not found"));
        if (!userId.equals(address.getUserId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "address does not belong to user");
        }
        repository.delete(address);
        return Map.of("status", "deleted");
    }
}
