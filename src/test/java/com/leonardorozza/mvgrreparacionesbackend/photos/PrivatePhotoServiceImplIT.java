package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.MomentoFoto;

import com.leonardorozza.mvgrreparacionesbackend.TestPostgres;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.closure.*;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportArtifactCodec;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportPackageException;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportPhotoReader;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.ExportWorkbookReader;
import com.leonardorozza.mvgrreparacionesbackend.cuenta.export.WorkshopExportSnapshotService;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.*;
import com.leonardorozza.mvgrreparacionesbackend.photos.storage.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipInputStream;
import java.security.MessageDigest;
import java.util.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.sql.Timestamp;
import java.util.concurrent.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoDtos.*;
import static org.assertj.core.api.Assertions.*;

/** Private photo state machine, deletion receipts and closure/export integration on the plain implementation; storage is a test port. */
@Testcontainers
class PrivatePhotoServiceImplIT {
    @Container static final PostgreSQLContainer PG=new PostgreSQLContainer(TestPostgres.IMAGE);
    static JdbcTemplate owner;
    PrivatePhotoServiceImpl service;
    MemoryStorage storage;
    Actor actor,employee,other;
    long repair;
    byte[] image;

    record Actor(long userId,long tallerId,UserRole role,long tokenVersion) { }

    @BeforeAll static void migrate() {
        var source=new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        owner=new JdbcTemplate(source);
    }
    @BeforeEach void setup() throws Exception {
        owner.execute("TRUNCATE public.talleres CASCADE");
        actor=actor("ADMIN");other=actor("ADMIN");
        owner.update("UPDATE users SET email_verificado=true WHERE id=?",actor.userId());
        long employeeId=owner.queryForObject("INSERT INTO users(username,password,email,role,taller_id,active,token_version) VALUES('Photo employee','fixture','employee-photo@fixture.test','USER',?,true,0) RETURNING id",Long.class,actor.tallerId());
        employee=new Actor(employeeId,actor.tallerId(),UserRole.USER,0);
        repair=repair(actor);storage=new MemoryStorage();
        service=newService(storage);
        image=png();
    }
    static PrivatePhotoServiceImpl newService(PrivatePhotoStorage storage) {
        return new PrivatePhotoServiceImpl(owner,new DataSourceTransactionManager(owner.getDataSource()),storage,30L*24*3600);
    }
    @AfterEach void close(){if(service!=null)service.close();}
    static byte[] png() throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",bytes);return bytes.toByteArray();
    }
    static String sha(byte[] bytes) throws Exception {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    static Actor actor(String role) {
        String identity=UUID.randomUUID().toString();
        long workshop=owner.queryForObject("INSERT INTO talleres (nombre) VALUES (?) RETURNING id",Long.class,"Photo fixture "+identity);
        long user=owner.queryForObject("INSERT INTO users (username, password, email, role, taller_id) VALUES (?, 'fixture-hash', ?, ?, ?) RETURNING id",Long.class,"fixture-"+identity,identity+"@ordenfix.test",role,workshop);
        return new Actor(user,workshop,UserRole.valueOf(role),0);
    }
    static long repair(Actor actor) {
        long client=owner.queryForObject("INSERT INTO clientes(nombre,apellido,telefono,taller_id) VALUES('Photo client','Fixture',?,?) RETURNING id",Long.class,UUID.randomUUID().toString().substring(0,12),actor.tallerId());
        long equipment=owner.queryForObject("INSERT INTO equipos(marca,modelo,cliente_id,taller_id) VALUES('Marca','Modelo',?,?) RETURNING id",Long.class,client,actor.tallerId());
        return owner.queryForObject("INSERT INTO reparaciones(equipo_id,taller_id,descripcion_problema,estado,fecha_ingreso,precio_estimado) VALUES(?,?,'Fixture','INGRESADO',current_date,50000) RETURNING id",Long.class,equipment,actor.tallerId());
    }
    static AuthenticatedUserPrincipal principal(Actor actor) {
        var user=User.builder().id(actor.userId()).email("fixture@ordenfix.test").password("fixture-password-hash").active(true).role(actor.role())
                .tokenVersion(actor.tokenVersion()).taller(Taller.builder().id(actor.tallerId()).activo(true).build()).build();
        return new AuthenticatedUserPrincipal(user);
    }
    Create body(Actor actor,long repair) throws Exception {
        return body(MomentoFoto.INGRESO);
    }
    Create body(MomentoFoto moment) throws Exception {
        return new Create("fixture.png","image/png",image.length,sha(image),moment,new Attestation(true));
    }
    Result<Intention> create(Actor actor,long repair,String key,Create body){return service.create(principal(actor),repair,key,body);}
    Intention create() throws Exception {return create(actor,repair,UUID.randomUUID().toString(),body(actor,repair)).value();}
    Intention createIn(long order) throws Exception {return createIn(order,MomentoFoto.INGRESO);}
    Intention createIn(long order,MomentoFoto moment) throws Exception {return create(actor,order,UUID.randomUUID().toString(),body(moment)).value();}
    Photo associateIn(long order) throws Exception {return associateIn(order,MomentoFoto.INGRESO);}
    Photo associateIn(long order,MomentoFoto moment) throws Exception {var id=createIn(order,moment).id();service.upload(principal(actor),order,id,"image/png",image);return service.finish(principal(actor),order,id).value();}
    Photo associate() throws Exception {var id=create().id();service.upload(principal(actor),repair,id,"image/png",image);return service.finish(principal(actor),repair,id).value();}
    long count(String table){return owner.queryForObject("SELECT count(*) FROM public."+table,Long.class);}
    String state(UUID id){return owner.queryForObject("SELECT estado FROM public.reparacion_fotos_privadas WHERE id=?",String.class,id);}
    static void code(Throwable failure,String code){assertThat(failure).isInstanceOf(PrivatePhotoException.class);assertThat(((PrivatePhotoException)failure).code()).isEqualTo(code);}
    @Test void restrictedWorkshopCannotCreateReadOrFinalizePrivatePhotos() throws Exception {
        var photo=associate();
        var pending=create();
        var command=body(actor,repair);
        long intentions=count("reparacion_fotos_privadas");
        restrictWorkshop();
        storage.reads.set(0);

        code(catchThrowable(()->service.requirements(principal(actor),repair)),"FOTO_ACTOR_NO_VALIDO");
        code(catchThrowable(()->service.photos(principal(actor),repair)),"FOTO_ACTOR_NO_VALIDO");
        code(catchThrowable(()->service.content(principal(actor),repair,photo.id())),"FOTO_ACTOR_NO_VALIDO");
        code(catchThrowable(()->service.finish(principal(actor),repair,pending.id())),"FOTO_ACTOR_NO_VALIDO");
        code(catchThrowable(()->create(actor,repair,UUID.randomUUID().toString(),command)),"FOTO_ACTOR_NO_VALIDO");
        assertThat(storage.reads.get()).isZero();
        assertThat(storage.uploads.get()).isEqualTo(1);
        assertThat(count("reparacion_fotos_privadas")).isEqualTo(intentions);
        assertThat(state(photo.id())).isEqualTo("ASOCIADA");
        assertThat(state(pending.id())).isEqualTo("AUTORIZADA");
        assertThat(service.cleanup()).as("closure alone does not delete retained associated evidence").isZero();
        assertThat(storage.assets).hasSize(1);
    }

    @Test void closureDuringUploadPreservesObjectKeyAndCleanupRecoversTheUnacknowledgedAsset() throws Exception {
        UUID id=create().id();
        storage.afterUpload=this::restrictWorkshop;
        code(catchThrowable(()->service.upload(principal(actor),repair,id,"image/png",image)),"FOTO_ACTOR_NO_VALIDO");
        String key="ordenfix-private/"+id;
        assertThat(storage.assets).containsKey(key);
        assertThat(state(id)).isEqualTo("AUTORIZADA");
        assertThat(owner.queryForMap("SELECT object_key,asset_id IS NULL AS unacknowledged,lease_id IS NOT NULL AS leased FROM reparacion_fotos_privadas WHERE id=?",id))
                .containsEntry("object_key",key).containsEntry("unacknowledged",true).containsEntry("leased",true);

        // Advance the persisted fixture deadlines without altering production retention or waiting in real time.
        fixture(()->owner.update("""
                UPDATE reparacion_fotos_privadas SET confirmado_en=statement_timestamp()-INTERVAL '16 minutes',
                    expira_en=statement_timestamp()-INTERVAL '1 minute',lease_hasta=statement_timestamp()-INTERVAL '1 second'
                WHERE id=?
                """,id));
        assertThat(service.cleanup()).isEqualTo(1);
        assertThat(state(id)).isEqualTo("ELIMINADA");
        assertThat(storage.assets).isEmpty();
        assertThat(storage.deleteAttempts).containsExactly(key);
        assertThat(owner.queryForObject("SELECT object_key FROM reparacion_fotos_privadas WHERE id=?",String.class,id)).isEqualTo(key);
    }

    /** Consumer fixture: real V34 confirmation, store, operation and effects; no disabled closure guard. */
    private UUID restrictWorkshop() {
        var tx=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource()));
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx.execute(status->{
            new WorkshopClosureGate(owner).lockExclusive(actor.tallerId());
            Clock clock=Clock.fixed(Instant.now().truncatedTo(ChronoUnit.MICROS),ZoneOffset.UTC);
            UUID reference=UUID.randomUUID();String proof=UUID.randomUUID().toString().replace("-","")+UUID.randomUUID().toString().replace("-","");
            long epoch=owner.queryForObject("SELECT token_version FROM users WHERE id=?",Long.class,actor.userId());
            long generation=owner.queryForObject("SELECT cierre_version FROM talleres WHERE id=?",Long.class,actor.tallerId());
            owner.update("""
                    INSERT INTO cuenta_cierre_confirmaciones(token_hash,user_id,taller_id,token_version,session_hash,proposito,
                        operacion_id,cierre_referencia,cierre_version,creada_en,expira_en)
                    VALUES(?,?,?,?,?,'CERRAR',?,?,?,?,?)
                    """,proof,actor.userId(),actor.tallerId(),epoch,"a".repeat(64),reference,reference,generation,
                    Timestamp.from(clock.instant()),Timestamp.from(clock.instant().plusSeconds(120)));
            owner.update("UPDATE cuenta_cierre_confirmaciones SET usada_en=? WHERE token_hash=?",Timestamp.from(clock.instant()),proof);
            var receipt=new WorkshopClosureStore(owner,clock).restrict(actor.tallerId(),actor.userId(),reference);
            owner.update("""
                    INSERT INTO cuenta_cierre_operaciones(operacion_id,taller_id,user_id,proposito,cierre_referencia,cierre_version,
                        request_digest,proof_hash,estado_resultante,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en,registrada_en)
                    VALUES(?,?,?,'CERRAR',?,?,?,?,'RESTRINGIDO','ordenfix-cierre/1',?,?,?,?)
                    """,reference,actor.tallerId(),actor.userId(),reference,generation+1,"b".repeat(64),proof,
                    Timestamp.from(receipt.confirmedAt()),Timestamp.from(receipt.reversibleUntil()),
                    Timestamp.from(receipt.deletionExpectedBy()),Timestamp.from(clock.instant()));
            new WorkshopClosureEffects(owner).enqueueClose(reference,reference,actor.tallerId(),actor.userId(),clock.instant());
            return reference;
        });
    }
    private static void fixture(Runnable action) {
        var tx=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource()));
        tx.executeWithoutResult(status->{owner.execute("SET LOCAL session_replication_role=replica");action.run();});
    }

    @Test void anAuthorizedPhotoFromTheRealProtocolIsIncludedInTheEncryptedExport() throws Exception {
        owner.update("UPDATE users SET email_verificado=true WHERE id=?",actor.userId());
        var photo=associate();
        var snapshots=new WorkshopExportSnapshotService(owner,new DataSourceTransactionManager(owner.getDataSource()));
        var snapshot=snapshots.capture(actor.userId(),actor.tallerId(),actor.tokenVersion());
        assertThat(snapshot.pendingPhotos()).hasSize(1);
        assertThat(snapshot.pendingPhotos().getFirst().id()).isEqualTo(photo.id());
        var checkpoints=new AtomicInteger();
        var files=new ExportPhotoReader(()->service).read(snapshot,actor.tokenVersion(),checkpoints::incrementAndGet);
        var codec=new ExportArtifactCodec(Map.of(1,Base64.getEncoder().encodeToString(new byte[32])),1);
        var context=new ExportArtifactCodec.Context(UUID.randomUUID(),actor.tallerId(),actor.userId());
        byte[] encrypted=codec.archive(context,snapshot,files);
        Map<String,byte[]> entries=new HashMap<>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(codec.decryptArchive(context,encrypted)),StandardCharsets.UTF_8)) {
            java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) {assertThat(entries.put(entry.getName(),zip.readAllBytes())).isNull();zip.closeEntry();}
        }
        String photoPath="archivos/fotos/"+photo.id()+".png";
        assertThat(entries.get(photoPath)).containsExactly(image);
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();
        var manifest=mapper.readTree(entries.get("manifest.json"));
        assertThat(manifest.path("exportacion_integral_completa").asBoolean()).isTrue();
        assertThat(manifest.path("archivos_pendientes").isEmpty()).isTrue();
        assertThat(ExportWorkbookReader.rows(entries.get("datos-del-taller.xlsx"),"Fotos").getFirst()).containsEntry("Archivo en el ZIP",photoPath);
        assertThat(checkpoints.get()).isGreaterThanOrEqualTo(2);
        assertThat(storage.uploads.get()).isEqualTo(1);
        assertThat(state(photo.id())).isEqualTo("ASOCIADA");
    }

    @Test void onlyAnAbsentFileIsReportedAsMissingAndAnOutageStillStopsTheExport() throws Exception {
        owner.update("UPDATE users SET email_verificado=true WHERE id=?",actor.userId());
        var photo=associate();
        var snapshots=new WorkshopExportSnapshotService(owner,new DataSourceTransactionManager(owner.getDataSource()));
        var snapshot=snapshots.capture(actor.userId(),actor.tallerId(),actor.tokenVersion());
        byte[] stored=storage.assets.remove("ordenfix-private/"+photo.id());

        var files=new ExportPhotoReader(()->service).read(snapshot,actor.tokenVersion(),()->{});
        assertThat(files).singleElement().satisfies(file->{assertThat(file.id()).isEqualTo(photo.id());assertThat(file.isMissing()).isTrue();});
        // People looking at the photo still get the usual answer.
        code(catchThrowable(()->service.content(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");

        stored[stored.length-1]^=1;storage.assets.put("ordenfix-private/"+photo.id(),stored);
        assertThatThrownBy(()->new ExportPhotoReader(()->service).read(snapshot,actor.tokenVersion(),()->{}))
                .isInstanceOfSatisfying(ExportPackageException.class,failure->assertThat(failure.code()).isEqualTo(ExportPackageException.Code.UNAVAILABLE));
        assertThatThrownBy(()->new ExportPhotoReader(()->null).read(snapshot,actor.tokenVersion(),()->{})).isInstanceOf(ExportPackageException.class);
    }

    @Test void deletingAPhotoAfterTheSnapshotVetoesExportThroughTheRealReadProtocol() throws Exception {
        owner.update("UPDATE users SET email_verificado=true WHERE id=?",actor.userId());
        var photo=associate();
        var snapshots=new WorkshopExportSnapshotService(owner,new DataSourceTransactionManager(owner.getDataSource()));
        var snapshot=snapshots.capture(actor.userId(),actor.tallerId(),actor.tokenVersion());
        assertThat(snapshot.pendingPhotos()).hasSize(1);
        service.delete(principal(employee),repair,photo.id());
        assertThat(state(photo.id())).isEqualTo("ELIMINADA");
        assertThat(storage.assets).isEmpty();
        var codec=new ExportArtifactCodec(Map.of(1,Base64.getEncoder().encodeToString(new byte[32])),1);
        var context=new ExportArtifactCodec.Context(UUID.randomUUID(),actor.tallerId(),actor.userId());
        var artifact=new java.util.concurrent.atomic.AtomicReference<byte[]>();
        assertThatThrownBy(()-> {
            var files=new ExportPhotoReader(()->service).read(snapshot,actor.tokenVersion(),()->{});
            artifact.set(codec.archive(context,snapshot,files));
        }).isInstanceOf(ExportPackageException.class).hasNoCause();
        assertThat(artifact.get()).isNull();
    }

    @Test void declarationAndIntentionCommitTogetherAndOnlyFinalizeAssociates() throws Exception {
        var intention=create();assertThat(intention.estado()).isEqualTo("AUTORIZADA");
        assertThat(service.photos(principal(actor),repair)).isEmpty();assertThat(storage.uploads.get()).isZero();
        assertThat(owner.queryForObject("SELECT atestacion_confirmada_en IS NOT NULL AND user_id=? FROM public.reparacion_fotos_privadas WHERE id=?",Boolean.class,actor.userId(),intention.id())).isTrue();
        service.upload(principal(actor),repair,intention.id(),"image/png",image);
        assertThat(service.photos(principal(actor),repair)).isEmpty();
        var result=service.finish(principal(actor),repair,intention.id());assertThat(result.reused()).isFalse();assertThat(result.value().createdAt()).isNotNull();
        assertThat(service.photos(principal(actor),repair)).containsExactly(result.value());
        assertThat(service.content(principal(employee),repair,intention.id()).bytes()).containsExactly(image);
    }
    @Test void closedOrdersFreezeTheirPhotosForAddingAndRemovingButStillAllowReading() throws Exception {
        for (String closed : List.of("ENTREGADO","CANCELADO","ABANDONADO")) for (MomentoFoto moment : MomentoFoto.values()) {
            // Delivery photos of a delivered order are the one allowed change, covered below.
            if (closed.equals("ENTREGADO") && moment==MomentoFoto.POST_REPARACION) continue;
            long open=repair(actor);
            var photoBefore=associateIn(open,moment);
            var pendingIntention=createIn(open,moment);
            owner.update("UPDATE reparaciones SET estado=? WHERE id=?",closed,open);
            var command=body(moment);

            var added=catchThrowable(()->create(actor,open,UUID.randomUUID().toString(),command));
            code(added,"REPARACION_CERRADA");
            assertThat(((PrivatePhotoException)added).status().value()).isEqualTo(409);
            assertThat(added).hasMessageContaining("ya no se puede modificar");
            code(catchThrowable(()->service.upload(principal(actor),open,pendingIntention.id(),"image/png",image)),"REPARACION_CERRADA");
            code(catchThrowable(()->service.finish(principal(actor),open,pendingIntention.id())),"REPARACION_CERRADA");
            code(catchThrowable(()->service.delete(principal(actor),open,photoBefore.id())),"REPARACION_CERRADA");

            assertThat(state(photoBefore.id())).isEqualTo("ASOCIADA");
            assertThat(service.photos(principal(actor),open)).extracting(Photo::id).containsExactly(photoBefore.id());
            assertThat(service.content(principal(actor),open,photoBefore.id()).bytes()).containsExactly(image);
        }
    }
    @Test void aDeliveredOrderStillAcceptsAddingAndRemovingDeliveryPhotos() throws Exception {
        long order=repair(actor);
        var before=associateIn(order,MomentoFoto.POST_REPARACION);
        var pending=createIn(order,MomentoFoto.POST_REPARACION);
        owner.update("UPDATE reparaciones SET estado='ENTREGADO' WHERE id=?",order);

        service.upload(principal(actor),order,pending.id(),"image/png",image);
        service.finish(principal(actor),order,pending.id());
        var added=associateIn(order,MomentoFoto.POST_REPARACION);
        service.delete(principal(actor),order,before.id());

        assertThat(state(before.id())).isEqualTo("ELIMINADA");
        assertThat(service.photos(principal(actor),order)).extracting(Photo::id).containsExactly(pending.id(),added.id());
    }
    @Test void retriesOfOperationsThatAlreadySucceededStillReplayOnceTheOrderIsClosed() throws Exception {
        long order=repair(actor);
        String key=UUID.randomUUID().toString();var command=body(actor,order);
        var first=create(actor,order,key,command);
        var removed=associateIn(order);
        service.delete(principal(actor),order,removed.id());
        owner.update("UPDATE reparaciones SET estado='ENTREGADO' WHERE id=?",order);

        assertThat(create(actor,order,key,command)).isEqualTo(new Result<>(first.value(),true));
        service.delete(principal(actor),order,removed.id());
        assertThat(state(removed.id())).isEqualTo("ELIMINADA");
        code(catchThrowable(()->create(actor,order,UUID.randomUUID().toString(),command)),"REPARACION_CERRADA");
    }
    @Test void aPhotoChangeWaitsForAnInFlightCloseAndThenSeesTheClosedOrder() throws Exception {
        long order=repair(actor);
        var photo=associateIn(order);
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        var tx=new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(owner.getDataSource()));
        var closing=new java.util.concurrent.CountDownLatch(1);
        var commit=new java.util.concurrent.CountDownLatch(1);
        var closer=java.util.concurrent.Executors.newSingleThreadExecutor();
        var close=closer.submit(()->tx.executeWithoutResult(status->{
            // A close in flight: state already changed, not yet committed.
            owner.update("UPDATE reparaciones SET estado='ENTREGADO' WHERE id=?",order);
            closing.countDown();
            try { commit.await(20,java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }));
        try {
            assertThat(closing.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var delete=executor.submit(()->catchThrowable(()->service.delete(principal(actor),order,photo.id())));
            // Without the row lock the guard reads the old committed state and the delete goes through.
            assertThatThrownBy(()->delete.get(1,java.util.concurrent.TimeUnit.SECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
            // Lock order: the waiting delete must not hold the photo row while it waits for the repair row.
            assertThat(owner.queryForList("SELECT id FROM reparacion_fotos_privadas WHERE id=? FOR UPDATE NOWAIT",photo.id())).hasSize(1);
            commit.countDown();close.get(10,java.util.concurrent.TimeUnit.SECONDS);
            code(delete.get(10,java.util.concurrent.TimeUnit.SECONDS),"REPARACION_CERRADA");
            assertThat(state(photo.id())).isEqualTo("ASOCIADA");
        } finally { commit.countDown();executor.shutdownNow();closer.shutdownNow(); }
    }
    @Test void openOrdersKeepAcceptingPhotoChangesInEveryOpenState() throws Exception {
        for (String open : List.of("INGRESADO","EN_PROCESO","COMPLETADO","LISTO_SIN_REPARAR")) for (MomentoFoto moment : MomentoFoto.values()) {
            long id=repair(actor);
            owner.update("UPDATE reparaciones SET estado=? WHERE id=?",open,id);
            var photo=associateIn(id,moment);
            service.delete(principal(actor),id,photo.id());
            assertThat(state(photo.id())).isEqualTo("ELIMINADA");
        }
    }
    @Test void sameKeyReusesIntentAndAnotherManifestFails() throws Exception {
        String key=UUID.randomUUID().toString();var body=body(actor,repair);var first=create(actor,repair,key,body);
        assertThat(create(actor,repair,key,body)).isEqualTo(new Result<>(first.value(),true));
        var changed=new Create("renamed.png",body.mimeType(),body.bytes(),body.sha256(),body.momento(),body.atestacion());
        code(catchThrowable(()->create(actor,repair,key,changed)),"IDEMPOTENCY_KEY_REUTILIZADA");
        assertThat(count("reparacion_fotos_privadas")).isEqualTo(1);
    }
    @Test void missingConfirmationRollsBackBeforeStorage() throws Exception {
        var input=body(actor,repair);var invalid=new Create(input.nombre(),input.mimeType(),input.bytes(),input.sha256(),input.momento(),null);
        code(catchThrowable(()->create(actor,repair,UUID.randomUUID().toString(),invalid)),"ATESTACION_REQUERIDA");
        assertThat(count("reparacion_fotos_privadas")).isZero();assertThat(storage.uploads.get()).isZero();
    }
    @Test void creatorOnlyUploadAndFinalizeButSameWorkshopCanReadDelete() throws Exception {
        var id=create().id();code(catchThrowable(()->service.upload(principal(employee),repair,id,"image/png",image)),"FOTO_ACTOR_NO_PERMITIDO");
        service.upload(principal(actor),repair,id,"image/png",image);
        code(catchThrowable(()->service.finish(principal(employee),repair,id)),"FOTO_ACTOR_NO_PERMITIDO");
        service.finish(principal(actor),repair,id);assertThat(service.content(principal(employee),repair,id).bytes()).containsExactly(image);
        service.delete(principal(employee),repair,id);assertThat(state(id)).isEqualTo("ELIMINADA");
    }
    @Test void foreignAndRevokedActorsCannotReadOrChangeStorage() throws Exception {
        var photo=associate();int uploads=storage.uploads.get();
        code(catchThrowable(()->service.content(principal(other),repair,photo.id())),"FOTO_NO_ENCONTRADA");
        code(catchThrowable(()->service.delete(principal(other),repair,photo.id())),"FOTO_NO_ENCONTRADA");
        owner.update("UPDATE users SET active=false WHERE id=?",actor.userId());
        code(catchThrowable(()->service.content(principal(actor),repair,photo.id())),"FOTO_ACTOR_NO_VALIDO");
        assertThat(storage.uploads.get()).isEqualTo(uploads);assertThat(storage.assets).hasSize(1);
    }
    @Test void invalidManifestBytesNeverReachProviderAndMayRetryCorrectBytes() throws Exception {
        var id=create().id();byte[] different=image.clone();different[different.length-1]^=1;
        code(catchThrowable(()->service.upload(principal(actor),repair,id,"image/png",different)),"FOTO_INVALIDA");
        assertThat(storage.uploads.get()).isZero();assertThat(state(id)).isEqualTo("AUTORIZADA");
        assertThat(service.upload(principal(actor),repair,id,"image/png",image).estado()).isEqualTo("SUBIDA");
    }
    @Test void lostUploadAcknowledgementFindsSamePrivateObjectOnRetry() throws Exception {
        var id=create().id();storage.failUpload.set(true);
        code(catchThrowable(()->service.upload(principal(actor),repair,id,"image/png",image)),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        assertThat(storage.assets).hasSize(1);assertThat(state(id)).isEqualTo("AUTORIZADA");
        service.upload(principal(actor),repair,id,"image/png",image);assertThat(storage.uploads.get()).isEqualTo(1);
        var first=service.finish(principal(actor),repair,id);var second=service.finish(principal(actor),repair,id);
        assertThat(second.reused()).isTrue();assertThat(second.value()).isEqualTo(first.value());
    }
    @Test void failedDeleteKeepsMetadataAndObjectIdentityForCleanup() throws Exception {
        var photo=associate();storage.failDelete.set(true);
        code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        assertThat(state(photo.id())).isEqualTo("LIMPIEZA_PENDIENTE");assertThat(storage.assets).hasSize(1);
        assertThat(service.photos(principal(actor),repair)).containsExactly(photo);
        assertThat(service.cleanup()).isEqualTo(1);assertThat(storage.assets).isEmpty();assertThat(state(photo.id())).isEqualTo("ELIMINADA");
        service.delete(principal(actor),repair,photo.id());assertThat(service.photos(principal(actor),repair)).isEmpty();
    }
    @Test void removalCannotLosePrivateObjectAndKeepsConfirmationAfterConfirmedDelete() throws Exception {
        var photo=associate();var failure=catchThrowable(()->owner.update("DELETE FROM reparaciones WHERE id=?",repair));
        assertThat(failure).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        var sql=(org.postgresql.util.PSQLException)((org.springframework.dao.DataIntegrityViolationException)failure).getMostSpecificCause();
        assertThat(sql.getSQLState()).isEqualTo("23514");
        assertThat(sql.getServerErrorMessage().getConstraint()).isEqualTo("foto_privada_borrado_pendiente");
        assertThat(storage.assets).hasSize(1);service.delete(principal(actor),repair,photo.id());
        owner.update("DELETE FROM reparaciones WHERE id=?",repair);
        assertThat(owner.queryForObject("SELECT atestacion_confirmada_en IS NOT NULL FROM reparacion_fotos_privadas WHERE id=?",Boolean.class,photo.id())).isTrue();
        assertThat(owner.queryForObject("SELECT reparacion_id IS NULL FROM reparacion_fotos_privadas WHERE id=?",Boolean.class,photo.id())).isTrue();
    }
    @Test void terminalUnassociatedIntentCleansItsRealStoredBytes() throws Exception {
        var id=create().id();service.upload(principal(actor),repair,id,"image/png",image);
        // Explicit supported maintenance transition, not time-travel or disabled guards.
        owner.update("UPDATE reparacion_fotos_privadas SET estado='EXPIRADA' WHERE id=?",id);
        assertThat(service.cleanup()).isEqualTo(1);assertThat(storage.assets).isEmpty();assertThat(state(id)).isEqualTo("ELIMINADA");
    }
    @Test void changedManifestIsRejectedByDatabaseImmutabilityGuard() throws Exception {
        var id=create().id();assertThatThrownBy(()->owner.update("UPDATE reparacion_fotos_privadas SET sha256=? WHERE id=?","0".repeat(64),id)).hasMessageContaining("identidad privada inmutable");
    }

    @Test void knownAssetIsDeletedEvenIfLookupByObjectKeyNoLongerFindsIt() throws Exception {
        var photo=associate();storage.hideLookup.set(true);
        service.delete(principal(actor),repair,photo.id());
        assertThat(storage.assets).isEmpty();assertThat(state(photo.id())).isEqualTo("ELIMINADA");
    }
    @Test void cleanupAdvancesPastMoreThanTenPermanentFailuresAndWrapsToRetryTheOldest() throws Exception {
        List<UUID> ids=new ArrayList<>();
        for(int index=0;index<12;index++) {
            UUID id=create().id();ids.add(id);
            service.upload(principal(actor),repair,id,"image/png",image);
            // Supported maintenance transition retains real stored bytes and canonical evidence.
            owner.update("UPDATE reparacion_fotos_privadas SET estado='EXPIRADA' WHERE id=?",id);
        }
        List<UUID> ordered=owner.queryForList("SELECT id FROM reparacion_fotos_privadas ORDER BY confirmado_en,id",UUID.class);
        assertThat(ordered).containsExactlyElementsOf(ids);
        List<String> keys=ordered.stream().map(id->"ordenfix-private/"+id).toList();
        storage.permanentDeleteFailures.addAll(keys.subList(0,11));

        assertThat(service.cleanup()).isZero();
        assertThat(storage.deleteAttempts).containsExactlyElementsOf(keys.subList(0,10));
        assertThat(storage.assets).hasSize(12);
        storage.deleteAttempts.clear();

        assertThat(service.cleanup()).isEqualTo(1);
        assertThat(storage.deleteAttempts).containsExactlyElementsOf(keys.subList(10,12));
        assertThat(state(ordered.getLast())).isEqualTo("ELIMINADA");
        assertThat(storage.assets).hasSize(11);
        storage.deleteAttempts.clear();

        // Exhausted suffix wraps to the beginning in this next pass, without an idle pass or unbounded loop.
        assertThat(service.cleanup()).isZero();
        assertThat(storage.deleteAttempts).containsExactlyElementsOf(keys.subList(0,10));
        assertThat(owner.queryForObject("SELECT count(*) FROM reparacion_fotos_privadas WHERE estado='LIMPIEZA_PENDIENTE'",Long.class)).isEqualTo(11);
        // Rows are still ahead of the cursor, so the next page follows quickly; a whole idle round then backs off.
        assertThat(service.nextCleanupIn()).contains(CONTINUE);
        assertThat(service.cleanup()).isZero();
        assertThat(service.nextCleanupIn()).contains(Duration.ofSeconds(60));
    }

    private Map<String,Object> deletion(UUID id) {
        return owner.queryForMap("SELECT * FROM reparacion_foto_eliminaciones WHERE foto_id=?",id);
    }
    private void confirmed(UUID id) {
        assertThat(deletion(id)).containsEntry("resultado","IDENTIDAD_ELIMINADA")
                .containsEntry("asset_id","asset-"+id).containsEntry("asset_version","1")
                .containsEntry("user_id",actor.userId()).containsEntry("taller_id",actor.tallerId());
        assertThat(deletion(id).get("confirmada_en")).isNotNull();
        assertThat(state(id)).isEqualTo("ELIMINADA");
    }
    @Test void durableTargetPrecedesProviderEffectAndSurvivesConfirmedPhotoTombstone() throws Exception {
        var photo=associate();
        storage.beforeDelete=()->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(deletion(photo.id())).containsEntry("resultado","PENDIENTE")
                    .containsEntry("asset_id","asset-"+photo.id()).containsEntry("asset_version","1");
            assertThat(deletion(photo.id()).get("identificada_en")).isNotNull();
        };
        service.delete(principal(actor),repair,photo.id());confirmed(photo.id());
        var original=deletion(photo.id());
        service.delete(principal(actor),repair,photo.id());
        assertThat(deletion(photo.id())).isEqualTo(original);assertThat(storage.deleteAttempts).hasSize(1);
        assertThat(owner.queryForObject("SELECT asset_id IS NULL AND asset_version IS NULL FROM reparacion_fotos_privadas WHERE id=?",Boolean.class,photo.id())).isTrue();
        owner.update("DELETE FROM reparaciones WHERE id=?",repair);
        assertThat(deletion(photo.id())).isEqualTo(original);
    }
    @Test void lostDeleteAcknowledgementLeavesPendingAndRetriesTheSameDurableAssetIdentity() throws Exception {
        var photo=associate();storage.failDeleteAfterEffect.set(true);
        code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        assertThat(storage.assets).isEmpty();assertThat(state(photo.id())).isEqualTo("LIMPIEZA_PENDIENTE");
        assertThat(deletion(photo.id())).containsEntry("resultado","PENDIENTE").containsEntry("confirmada_en",null);
        assertThat(service.cleanup()).isEqualTo(1);confirmed(photo.id());
        assertThat(storage.deleteIdentities).containsExactly("asset-"+photo.id(),"asset-"+photo.id());
    }
    @Test void failedEvidenceCompletionAfterRemoteEffectKeepsIdentityForLaterReconciliation() throws Exception {
        var photo=associate();storage.afterDelete=()->rejectReceiptWrites("UPDATE");
        try {
            code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
            assertThat(storage.assets).isEmpty();assertThat(state(photo.id())).isEqualTo("LIMPIEZA_PENDIENTE");
            assertThat(deletion(photo.id())).containsEntry("resultado","PENDIENTE").containsEntry("confirmada_en",null);
        } finally {storage.afterDelete=()->{};allowReceiptWrites();}
        assertThat(service.cleanup()).isEqualTo(1);confirmed(photo.id());
        assertThat(storage.deleteIdentities).containsExactly("asset-"+photo.id(),"asset-"+photo.id());
    }
    @Test void unwritableReceiptCannotProduceAProviderEffect() throws Exception {
        var photo=associate();rejectReceiptWrites("INSERT");
        try {
            code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
            assertThat(storage.deleteAttempts).isEmpty();assertThat(count("reparacion_foto_eliminaciones")).isZero();
            assertThat(storage.assets).hasSize(1);assertThat(state(photo.id())).isEqualTo("ASOCIADA");
        } finally {allowReceiptWrites();}
    }
    /** Simulates a receipt table that refuses writes; the service must fail closed around the provider call. */
    private static void rejectReceiptWrites(String operation) {
        owner.execute("CREATE OR REPLACE FUNCTION test_reject_receipt() RETURNS TRIGGER LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'receipt write rejected by test'; END $$");
        owner.execute("CREATE TRIGGER test_reject_receipt BEFORE "+operation+" ON reparacion_foto_eliminaciones FOR EACH ROW EXECUTE FUNCTION test_reject_receipt()");
    }
    private static void allowReceiptWrites() {
        owner.execute("DROP TRIGGER IF EXISTS test_reject_receipt ON reparacion_foto_eliminaciones");
        owner.execute("DROP FUNCTION IF EXISTS test_reject_receipt()");
    }
    @Test void noRemoteIdentityIsAnAbsenceObservationAndNeverAnIdentityDeletionReceipt() throws Exception {
        UUID id=create().id();service.delete(principal(actor),repair,id);
        assertThat(state(id)).isEqualTo("ELIMINADA");
        assertThat(deletion(id)).containsEntry("resultado","AUSENCIA_OBSERVADA_SIN_IDENTIDAD")
                .containsEntry("asset_id",null).containsEntry("asset_version",null)
                .containsEntry("identificada_en",null).containsEntry("confirmada_en",null);
        assertThat(deletion(id).get("observada_en")).isNotNull();assertThat(storage.deleteAttempts).isEmpty();
    }
    @Test void unacknowledgedRemoteBytesMustMatchManifestBeforeIdentityCanBeAdoptedForDeletion() throws Exception {
        UUID id=create().id();storage.failUpload.set(true);
        code(catchThrowable(()->service.upload(principal(actor),repair,id,"image/png",image)),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        byte[] changed=image.clone();changed[changed.length-1]^=1;storage.assets.put("ordenfix-private/"+id,changed);
        owner.update("UPDATE reparacion_fotos_privadas SET estado='EXPIRADA' WHERE id=?",id);
        assertThat(service.cleanup()).isZero();assertThat(state(id)).isEqualTo("LIMPIEZA_PENDIENTE");
        assertThat(storage.deleteAttempts).isEmpty();assertThat(deletion(id)).containsEntry("resultado","PENDIENTE").containsEntry("asset_id",null);
        storage.assets.put("ordenfix-private/"+id,image.clone());
        storage.beforeDelete=()->assertThat(deletion(id)).containsEntry("asset_id","asset-"+id);
        assertThat(service.cleanup()).isEqualTo(1);confirmed(id);
    }
    @Test void concurrentApiAndWorkerShareOneImmutableReceiptAndExactRemoteIdentity() throws Exception {
        var photo=associate();var entered=new CountDownLatch(2);var firstEntered=new CountDownLatch(1);var release=new CountDownLatch(1);
        storage.beforeDelete=()->{
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            entered.countDown();firstEntered.countDown();try {assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();}
            catch(InterruptedException failure){Thread.currentThread().interrupt();throw new IllegalStateException(failure);}
        };
        try(var executor=Executors.newFixedThreadPool(2)) {
            var first=executor.submit(()->service.delete(principal(actor),repair,photo.id()));
            assertThat(firstEntered.await(10,TimeUnit.SECONDS)).isTrue();
            var second=executor.submit(service::cleanup);
            try {assertThat(entered.await(10,TimeUnit.SECONDS)).isTrue();} finally {release.countDown();}
            first.get(15,TimeUnit.SECONDS);assertThat(second.get(15,TimeUnit.SECONDS)).isEqualTo(1);
        } finally {release.countDown();}
        confirmed(photo.id());assertThat(count("reparacion_foto_eliminaciones")).isEqualTo(1);
        assertThat(storage.deleteIdentities).containsExactly("asset-"+photo.id(),"asset-"+photo.id());
    }
    @Test void closureInventorySeparatesConfirmedDeletionFromAbsenceObservationAndForeignPhotos() throws Exception {
        var photo=associate();service.delete(principal(actor),repair,photo.id());
        UUID absent=create().id();service.delete(principal(actor),repair,absent);
        long otherRepair=repair(other);create(other,otherRepair,UUID.randomUUID().toString(),body(other,otherRepair));
        UUID closure=restrictWorkshop();
        var inventory=new WorkshopClosureDeletionInventory(owner,new DataSourceTransactionManager(owner.getDataSource()),Clock.systemUTC());
        var result=inventory.inspect(actor.tallerId(),closure);
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTO_DELETION_TARGETS)).isEqualTo(2);
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTO_DELETIONS_CONFIRMED)).isEqualTo(1);
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTO_ABSENCE_ONLY)).isEqualTo(1);
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTO_DELETIONS_PENDING)).isZero();
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTOS_DELETED_WITHOUT_RECEIPT)).isZero();
        assertThat(result.categories().get(WorkshopClosureDeletionInventory.Category.PRIVATE_PHOTOS).reviewReasons())
                .contains(WorkshopClosureDeletionInventory.ReviewReason.PHOTO_DELETION_RECONCILIATION_REQUIRED);
    }

    @Test void aPendingPhotoCannotBecomeDeletedWithoutItsDurableObservation() throws Exception {
        UUID id=create().id();
        owner.update("UPDATE reparacion_fotos_privadas SET estado='LIMPIEZA_PENDIENTE' WHERE id=?",id);
        assertSqlGuard(()->owner.update("UPDATE reparacion_fotos_privadas SET estado='ELIMINADA' WHERE id=?",id),"falta observacion durable");
        assertThat(state(id)).isEqualTo("LIMPIEZA_PENDIENTE");assertThat(count("reparacion_foto_eliminaciones")).isZero();
    }
    @Test void databaseRejectsForeignTargetIdentityRemappingAndConfirmationWithoutAtomicTombstone() throws Exception {
        UUID absent=create().id();
        owner.update("UPDATE reparacion_fotos_privadas SET estado='LIMPIEZA_PENDIENTE' WHERE id=?",absent);
        assertSqlGuard(()->owner.update("""
                INSERT INTO reparacion_foto_eliminaciones(foto_id,user_id,taller_id,object_key)
                VALUES(?,?,?,?)
                """,absent,other.userId(),other.tallerId(),"ordenfix-private/"+absent),"objetivo de eliminacion privado no disponible");
        var photo=associate();storage.failDelete.set(true);
        code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        var target=deletion(photo.id());
        assertSqlGuard(()->owner.update("UPDATE reparacion_foto_eliminaciones SET asset_id='replacement' WHERE foto_id=?",photo.id()),"observacion remota de eliminacion invalida");
        assertSqlGuard(()->owner.update("""
                UPDATE reparacion_foto_eliminaciones SET resultado='IDENTIDAD_ELIMINADA',
                    observada_en=statement_timestamp(),confirmada_en=statement_timestamp() WHERE foto_id=?
                """,photo.id()),"observacion y foto privada inconsistentes");
        assertThat(deletion(photo.id())).isEqualTo(target);assertThat(state(photo.id())).isEqualTo("LIMPIEZA_PENDIENTE");
        assertSqlGuard(()->owner.update("DELETE FROM reparacion_foto_eliminaciones WHERE foto_id=?",photo.id()),"objetivo de eliminacion privado inmutable");
    }

    @Test void aHistoricalTombstoneWithoutEvidenceIsReportedAndNeverBackfilledByReplay() throws Exception {
        var photo=associate();service.delete(principal(actor),repair,photo.id());
        // Owner-only disposable fixture represents a pre-V35 tombstone. This is not an upgrade test:
        // the missing receipt intentionally models evidence that history never recorded.
        owner.execute("TRUNCATE reparacion_foto_eliminaciones");
        var original=owner.queryForMap("SELECT * FROM reparacion_fotos_privadas WHERE id=?",photo.id());
        int providerCalls=storage.deleteAttempts.size();
        service.delete(principal(actor),repair,photo.id());
        assertThat(count("reparacion_foto_eliminaciones")).isZero();
        assertThat(storage.deleteAttempts).hasSize(providerCalls);
        assertThat(owner.queryForMap("SELECT * FROM reparacion_fotos_privadas WHERE id=?",photo.id())).isEqualTo(original);
        UUID closure=restrictWorkshop();
        var inventory=new WorkshopClosureDeletionInventory(owner,new DataSourceTransactionManager(owner.getDataSource()),Clock.systemUTC());
        var result=inventory.inspect(actor.tallerId(),closure);
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTOS_DELETED_WITHOUT_RECEIPT)).isEqualTo(1);
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTO_DELETION_TARGETS)).isZero();
        assertThat(result.count(WorkshopClosureDeletionInventory.Metric.PRIVATE_PHOTO_DELETIONS_CONFIRMED)).isZero();
        assertThat(result.categories().get(WorkshopClosureDeletionInventory.Category.PRIVATE_PHOTOS).reviewReasons())
                .contains(WorkshopClosureDeletionInventory.ReviewReason.PHOTO_DELETION_RECONCILIATION_REQUIRED);
    }

    @Test void operationalErasureDetachesOnlyAConfirmedPhotoAndPreservesItsEvidence() throws Exception {
        var photo=associate();service.delete(principal(actor),repair,photo.id());confirmed(photo.id());
        var receipt=deletion(photo.id());
        UUID closure=expiredOperationalClosure();
        var progress=new WorkshopOperationalDeletionProgress(owner,new DataSourceTransactionManager(owner.getDataSource()));
        assertThat(progress.read(actor.tallerId(),closure).photosPending()).isFalse();
        var photoBefore=owner.queryForMap("SELECT * FROM reparacion_fotos_privadas WHERE id=?",photo.id());
        int calls=storage.deleteAttempts.size();
        assertThatThrownBy(()->owner.update("DELETE FROM reparaciones WHERE id=?",repair)).isInstanceOf(RuntimeException.class);
        var deletionService=new WorkshopOperationalDeletionService(owner,new DataSourceTransactionManager(owner.getDataSource()),true);
        var result=deletionService.deleteBatch(actor.tallerId(),closure,UUID.randomUUID(),WorkshopOperationalDeletionService.Category.REPARACIONES);
        assertThat(result.status()).isEqualTo(WorkshopOperationalDeletionService.Status.DELETED);
        assertThat(result.deleted()).isEqualTo(1);
        var afterDeletion=progress.read(actor.tallerId(),closure);
        assertThat(afterDeletion.photosPending()).isFalse();
        assertThat(afterDeletion.remaining()).containsEntry(WorkshopOperationalDeletionService.Category.REPARACIONES,0L);
        var photoAfter=owner.queryForMap("SELECT * FROM reparacion_fotos_privadas WHERE id=?",photo.id());
        assertThat(photoAfter).containsEntry("reparacion_id",null).containsEntry("reparacion_original_id",repair);
        photoBefore.remove("reparacion_id");photoAfter.remove("reparacion_id");assertThat(photoAfter).isEqualTo(photoBefore);
        assertThat(deletion(photo.id())).isEqualTo(receipt);
        assertThat(storage.deleteAttempts).hasSize(calls);
        assertThat(owner.queryForObject("SELECT cierre_estado FROM talleres WHERE id=?",String.class,actor.tallerId())).isEqualTo("RESTRINGIDO");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"ASSOCIATED","ABSENCE_ONLY","MISSING_RECEIPT"})
    void operationalErasureCannotTreatPendingOrUnprovenPhotoDeletionAsComplete(String kind) throws Exception {
        UUID id;
        if(kind.equals("ABSENCE_ONLY")) {id=create().id();service.delete(principal(actor),repair,id);}
        else {
            id=associate().id();
            if(kind.equals("MISSING_RECEIPT")) {
                service.delete(principal(actor),repair,id);
                // Disposable historical fixture, as in the existing pre-V35 tombstone test.
                owner.execute("TRUNCATE reparacion_foto_eliminaciones");
            }
        }
        UUID closure=expiredOperationalClosure();
        var progress=new WorkshopOperationalDeletionProgress(owner,new DataSourceTransactionManager(owner.getDataSource()));
        assertThat(progress.read(actor.tallerId(),closure).photosPending()).isTrue();
        var before=owner.queryForMap("SELECT to_jsonb(f)::text AS content,xmin::text AS version FROM reparacion_fotos_privadas f WHERE id=?",id);
        long receipts=count("cuenta_borrado_lotes");int calls=storage.deleteAttempts.size();
        var deletionService=new WorkshopOperationalDeletionService(owner,new DataSourceTransactionManager(owner.getDataSource()),true);
        assertThatThrownBy(()->deletionService.deleteBatch(actor.tallerId(),closure,UUID.randomUUID(),WorkshopOperationalDeletionService.Category.REPARACIONES))
                .isInstanceOf(WorkshopOperationalDeletionService.Rejected.class).hasNoCause();
        assertThat(owner.queryForObject("SELECT count(*) FROM reparaciones WHERE id=?",Long.class,repair)).isEqualTo(1);
        assertThat(owner.queryForMap("SELECT to_jsonb(f)::text AS content,xmin::text AS version FROM reparacion_fotos_privadas f WHERE id=?",id)).isEqualTo(before);
        assertThat(count("cuenta_borrado_lotes")).isEqualTo(receipts);assertThat(count("cuenta_borrado_contextos")).isZero();
        assertThat(storage.deleteAttempts).hasSize(calls);
    }

    /** Historical consumer fixture with real V33 guards; no production clock or policy is changed. */
    private UUID expiredOperationalClosure() {
        UUID reference=UUID.randomUUID();
        var tx=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(owner.getDataSource()));
        tx.executeWithoutResult(status->{
            new WorkshopClosureGate(owner).lockExclusive(actor.tallerId());
            var confirmed=owner.queryForObject("SELECT clock_timestamp()-INTERVAL '8 days'",OffsetDateTime.class);
            owner.update("UPDATE users SET token_version=token_version+1 WHERE taller_id=?",actor.tallerId());
            owner.update("""
                    INSERT INTO cuenta_cierres(referencia,taller_id,titular_id,generacion,estado,politica,confirmado_en,reversible_hasta,eliminacion_prevista_en)
                    VALUES(?,?,?,1,'RESTRINGIDO','ordenfix-cierre/1',?,?,?)
                    """,reference,actor.tallerId(),actor.userId(),confirmed,confirmed.plusDays(7),confirmed.plusDays(37));
            owner.update("""
                    UPDATE talleres SET cierre_estado='RESTRINGIDO',cierre_version=1,cierre_referencia=?,cierre_confirmado_en=?,
                      cierre_reversible_hasta=?,cierre_eliminacion_prevista_en=? WHERE id=?
                    """,reference,confirmed,confirmed.plusDays(7),confirmed.plusDays(37),actor.tallerId());
        });
        return reference;
    }

    private static void assertSqlGuard(Runnable action,String message) {
        Throwable failure=catchThrowable(action::run);
        assertThat(failure).isInstanceOf(org.springframework.dao.DataAccessException.class);
        var sql=(org.postgresql.util.PSQLException)((org.springframework.dao.DataAccessException)failure).getMostSpecificCause();
        assertThat(sql.getSQLState()).isEqualTo("23514");
        assertThat(sql.getServerErrorMessage().getMessage()).contains(message);
    }

    @Test void requirementsExposeTheFixedAttestationTextAndTheLimits() {
        var requirements=service.requirements(principal(actor),repair);
        assertThat(requirements.atestacionTexto()).isEqualTo("Confirmo que el cliente autorizó registrar fotos de su equipo.");
        assertThat(requirements.limites().maxFotos()).isEqualTo(100);
        assertThat(requirements.limites().mimeTypes()).containsExactlyInAnyOrder("image/jpeg","image/png");
        code(catchThrowable(()->service.requirements(principal(other),repair)),"FOTO_NO_ENCONTRADA");
    }
    @Test void anUnconfirmedAttestationIsRejectedWith422AndStoresNothing() throws Exception {
        var input=body(actor,repair);
        var failure=catchThrowable(()->create(actor,repair,UUID.randomUUID().toString(),new Create(input.nombre(),input.mimeType(),input.bytes(),input.sha256(),input.momento(),new Attestation(false))));
        code(failure,"ATESTACION_REQUERIDA");assertThat(((PrivatePhotoException)failure).status().value()).isEqualTo(422);
        assertThat(count("reparacion_fotos_privadas")).isZero();
    }
    @Test void malformedKeysAndManifestsAreRejectedBeforeAnyRow() throws Exception {
        var ok=body(actor,repair);
        code(catchThrowable(()->create(actor,repair,null,ok)),"FOTO_INVALIDA");
        code(catchThrowable(()->create(actor,repair,"not-a-uuid",ok)),"FOTO_INVALIDA");
        code(catchThrowable(()->create(actor,repair,UUID.randomUUID().toString(),null)),"FOTO_INVALIDA");
        for(var bad:List.of(new Create(" ","image/png",ok.bytes(),ok.sha256(),ok.momento(),ok.atestacion()),
                new Create("a.gif","image/gif",ok.bytes(),ok.sha256(),ok.momento(),ok.atestacion()),
                new Create("a.png","image/png",5,ok.sha256(),ok.momento(),ok.atestacion()),
                new Create("a.png","image/png",ok.bytes(),"ABC",ok.momento(),ok.atestacion()),
                new Create("a.png","image/png",ok.bytes(),ok.sha256(),null,ok.atestacion())))
            code(catchThrowable(()->create(actor,repair,UUID.randomUUID().toString(),bad)),"FOTO_INVALIDA");
        assertThat(count("reparacion_fotos_privadas")).isZero();
    }
    @Test void aKeyIsScopedToTheWorkshopAndNeverSharedAcrossActors() throws Exception {
        String key=UUID.randomUUID().toString();create(actor,repair,key,body(actor,repair));
        code(catchThrowable(()->create(employee,repair,key,body(employee,repair))),"IDEMPOTENCY_KEY_REUTILIZADA");
        long otherRepair=repair(other);
        assertThat(create(other,otherRepair,key,body(other,otherRepair)).reused()).isFalse();
        assertThat(count("reparacion_fotos_privadas")).isEqualTo(2);
    }
    @Test void aRepairAcceptsAtMostOneHundredLivePhotos() throws Exception {
        for(int index=0;index<100;index++)create();
        code(catchThrowable(this::create),"FOTO_LIMITE_ALCANZADO");
        assertThat(count("reparacion_fotos_privadas")).isEqualTo(100);
    }

    private static final Duration CONTINUE=Duration.ofSeconds(5);

    /** Moves persisted deadlines so that the row becomes eligible one second from now. */
    private void dueInOneSecond(String assignments,UUID id) {
        fixture(()->owner.update("UPDATE reparacion_fotos_privadas SET "+assignments+" WHERE id=?",id));
    }
    private void passAtThePlannedMomentFindsTheRow(UUID id) throws Exception {
        Duration next=service.nextCleanupIn().orElseThrow();
        assertThat(next).isBetween(Duration.ofSeconds(1),Duration.ofMillis(2_100));
        assertThat(service.cleanup()).isZero();
        Thread.sleep(next.toMillis());
        assertThat(service.cleanup()).isEqualTo(1);
        assertThat(state(id)).isEqualTo("ELIMINADA");
    }
    @Test void nothingIsPlannedWithoutLivePhotos() throws Exception {
        assertThat(service.nextCleanupIn()).isEmpty();
        var id=create().id();service.delete(principal(actor),repair,id);
        assertThat(service.nextCleanupIn()).isEmpty();
    }
    @Test void anIntentionIsDueAtItsExpiryAndAnAssociatedPhotoOnlyAtTheEndOfRetention() throws Exception {
        create();
        assertThat(service.nextCleanupIn().orElseThrow()).isBetween(Duration.ofMinutes(14),Duration.ofMinutes(15).plusSeconds(1));
        owner.execute("TRUNCATE public.reparacion_fotos_privadas CASCADE");
        associate();
        assertThat(service.nextCleanupIn().orElseThrow()).isBetween(Duration.ofDays(29),Duration.ofDays(30).plusSeconds(1));
    }
    @Test void aPassAtTheExpiryMomentFindsTheAbandonedIntention() throws Exception {
        var id=create().id();
        dueInOneSecond("expira_en=statement_timestamp()+INTERVAL '1 second'",id);
        passAtThePlannedMomentFindsTheRow(id);
    }
    @Test void aPassAtTheRetentionMomentFindsTheAssociatedPhoto() throws Exception {
        var id=associate().id();
        dueInOneSecond("expira_en=confirmado_en+INTERVAL '1 microsecond',retener_hasta=statement_timestamp()+INTERVAL '1 second'",id);
        passAtThePlannedMomentFindsTheRow(id);
    }
    @Test void aLeaseDefersTheMomentUntilItEnds() throws Exception {
        var id=create().id();
        dueInOneSecond("expira_en=confirmado_en+INTERVAL '1 microsecond',lease_id=gen_random_uuid(),lease_hasta=statement_timestamp()+INTERVAL '1 second'",id);
        passAtThePlannedMomentFindsTheRow(id);
    }
    private UUID failingDeletion() throws Exception {
        var id=associate().id();
        storage.permanentDeleteFailures.add("ordenfix-private/"+id);
        code(catchThrowable(()->service.delete(principal(actor),repair,id)),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        return id;
    }
    @Test void failuresBackOffDoublingUpToSixHoursAndAnyCleanedPhotoResetsIt() throws Exception {
        var id=failingDeletion();
        assertThat(service.nextCleanupIn()).contains(CONTINUE); // first look
        for(long seconds : new long[]{60,120,240,480,960,1920,3840,7680,15360,21600,21600}) {
            assertThat(service.cleanup()).isZero();
            assertThat(service.nextCleanupIn()).contains(Duration.ofSeconds(seconds));
            assertThat(service.nextCleanupIn()).as("asking again is not another failure").contains(Duration.ofSeconds(seconds));
        }
        // A backoff never delays a row whose own moment comes earlier.
        var waiting=create().id();
        assertThat(service.nextCleanupIn().orElseThrow()).isBetween(Duration.ofMinutes(14),Duration.ofMinutes(15).plusSeconds(1));
        owner.update("UPDATE reparacion_fotos_privadas SET estado='EXPIRADA' WHERE id=?",waiting);
        assertThat(service.cleanup()).isEqualTo(1);
        assertThat(service.nextCleanupIn()).contains(CONTINUE);
        assertThat(service.cleanup()).isZero();
        assertThat(service.nextCleanupIn()).contains(Duration.ofSeconds(60));
        storage.permanentDeleteFailures.clear();
        assertThat(service.cleanup()).isEqualTo(1);
        assertThat(service.nextCleanupIn()).isEmpty();
        confirmed(id);
    }
    @Test void aPassThatBreaksBacksOffInsteadOfLooping() throws Exception {
        var jdbc=org.mockito.Mockito.spy(owner);
        var broken=new PrivatePhotoServiceImpl(jdbc,new DataSourceTransactionManager(owner.getDataSource()),storage,30L*24*3600);
        owner.update("UPDATE reparacion_fotos_privadas SET estado='EXPIRADA' WHERE id=?",create().id());
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataRetrievalFailureException("synthetic"))
                .when(jdbc).query(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<Object>>any());
        code(catchThrowable(broken::cleanup),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        assertThat(broken.nextCleanupIn()).contains(Duration.ofSeconds(60));
    }
    @Test void creatingAnIntentionPlansItsExpiryOnceAndAFailedDeletionPlansARetry() throws Exception {
        List<Duration> planned=new ArrayList<>();
        service.onCleanupNeeded(planned::add);
        String key=UUID.randomUUID().toString();var command=body(actor,repair);
        create(actor,repair,key,command);
        assertThat(planned).containsExactly(Duration.ofMinutes(15).plusSeconds(1));
        create(actor,repair,key,command);
        assertThat(planned).hasSize(1);
        var photo=associate();planned.clear();
        storage.failDelete.set(true);
        code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        assertThat(planned).containsExactly(Duration.ofSeconds(60));
        planned.clear();
        service.delete(principal(actor),repair,photo.id());
        assertThat(planned).isEmpty();
    }
    @Test void aFailingPlannerNeverFailsTheRequest() throws Exception {
        var calls=new AtomicInteger();
        service.onCleanupNeeded(delay->{calls.incrementAndGet();throw new IllegalStateException("synthetic planner failure");});
        var photo=associate();storage.failDelete.set(true);
        code(catchThrowable(()->service.delete(principal(actor),repair,photo.id())),"FOTOS_PRIVADAS_NO_DISPONIBLES");
        assertThat(calls.get()).isEqualTo(2);
    }

    static final class MemoryStorage implements PrivatePhotoStorage {
        final Map<String,byte[]> assets=new ConcurrentHashMap<>();final AtomicInteger uploads=new AtomicInteger(),reads=new AtomicInteger();
        Runnable afterUpload=()->{},beforeDelete=()->{},afterDelete=()->{};
        final Set<String> permanentDeleteFailures=new HashSet<>();final List<String> deleteAttempts=new CopyOnWriteArrayList<>(),deleteIdentities=new CopyOnWriteArrayList<>();
        final AtomicBoolean failUpload=new AtomicBoolean(),failDelete=new AtomicBoolean(),hideLookup=new AtomicBoolean(),failDeleteAfterEffect=new AtomicBoolean();
        @Override public StoredAsset upload(String key,String mime,byte[] content){uploads.incrementAndGet();assets.put(key,content.clone());afterUpload.run();if(failUpload.getAndSet(false))throw new PrivatePhotoStorageException(PrivatePhotoStorageException.Reason.UNAVAILABLE);return asset(key);}
        @Override public Optional<StoredAsset> find(String key){return !hideLookup.get() && assets.containsKey(key)?Optional.of(asset(key)):Optional.empty();}
        StoredAsset asset(String key){return new StoredAsset("asset-"+key.substring(key.lastIndexOf('/')+1),key,"image/png",assets.get(key).length,"1");}
        @Override public byte[] read(StoredAsset expected,int max){reads.incrementAndGet();return assets.get(expected.objectKey()).clone();}
        @Override public void delete(String key,String id){
            beforeDelete.run();deleteAttempts.add(key);deleteIdentities.add(id);
            if(permanentDeleteFailures.contains(key) || failDelete.getAndSet(false))throw new PrivatePhotoStorageException(PrivatePhotoStorageException.Reason.UNAVAILABLE);
            assets.remove(key);afterDelete.run();
            if(failDeleteAfterEffect.getAndSet(false))throw new PrivatePhotoStorageException(PrivatePhotoStorageException.Reason.UNAVAILABLE);
        }
    }
}
