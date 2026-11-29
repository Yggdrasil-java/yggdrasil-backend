package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.application.ReferenceListService;
import dev.yggdrasil.backend.api.dto.EntriesMutationRequest;
import dev.yggdrasil.backend.api.dto.ReferenceListRequest;
import dev.yggdrasil.core.masterdata.ReferenceList;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class ReferenceListController {

    private final ReferenceListService listService;

    public ReferenceListController(ReferenceListService listService) {
        this.listService = listService;
    }

    @GetMapping("/mandators/{mandatorId}/lists")
    public List<ReferenceList> listMandatorLists(@PathVariable String mandatorId) {
        return listService.listByMandator(mandatorId);
    }

    @GetMapping("/lists/global")
    public List<ReferenceList> listGlobalLists() {
        return listService.listByMandator(null);
    }

    @GetMapping("/mandators/{mandatorId}/lists/{listName}")
    public ReferenceList findMandatorList(@PathVariable String mandatorId, @PathVariable String listName) {
        return listService.get(mandatorId, listName);
    }

    @PutMapping("/mandators/{mandatorId}/lists/{listName}")
    public ReferenceList upsertMandatorList(
        @PathVariable String mandatorId,
        @PathVariable String listName,
        @RequestBody ReferenceListRequest request
    ) {
        return listService.upsert(mandatorId, listName, request.description(), request.caseInsensitive(), request.entries());
    }

    @PutMapping("/lists/global/{listName}")
    public ReferenceList upsertGlobalList(
        @PathVariable String listName,
        @RequestBody ReferenceListRequest request
    ) {
        return listService.upsert(null, listName, request.description(), request.caseInsensitive(), request.entries());
    }

    @PostMapping("/mandators/{mandatorId}/lists/{listName}/entries")
    public ReferenceList addMandatorEntries(
        @PathVariable String mandatorId,
        @PathVariable String listName,
        @RequestBody EntriesMutationRequest request
    ) {
        return listService.addEntries(mandatorId, listName, request.entries());
    }

    @DeleteMapping("/mandators/{mandatorId}/lists/{listName}/entries")
    public ReferenceList removeMandatorEntries(
        @PathVariable String mandatorId,
        @PathVariable String listName,
        @RequestBody EntriesMutationRequest request
    ) {
        return listService.removeEntries(mandatorId, listName, request.entries());
    }

    @DeleteMapping("/mandators/{mandatorId}/lists/{listName}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMandatorList(@PathVariable String mandatorId, @PathVariable String listName) {
        listService.delete(mandatorId, listName);
    }

    @DeleteMapping("/lists/global/{listName}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGlobalList(@PathVariable String listName) {
        listService.delete(null, listName);
    }
}
